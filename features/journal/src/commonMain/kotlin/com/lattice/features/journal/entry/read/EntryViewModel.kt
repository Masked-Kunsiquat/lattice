package com.lattice.features.journal.entry.read

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.lattice.core.ai.DetailSuggester
import com.lattice.core.ai.GIFT_IDEA
import com.lattice.core.ai.GroundedSuggestion
import com.lattice.core.ai.MAX_PEOPLE
import com.lattice.core.ai.MAX_SENTENCES
import com.lattice.core.ai.NanoInitResult
import com.lattice.core.ai.NanoInitializer
import com.lattice.core.ai.OnDeviceAiException
import com.lattice.core.ai.SuggestionRequest
import com.lattice.core.ai.ground
import com.lattice.core.ai.splitSentences
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.model.PersonRef
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.tokens.renderTokens
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import com.lattice.core.data.util.getOrThrow
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.refusalText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_could_not_save
import com.lattice.features.journal.resources.message_nothing_found
import com.lattice.features.journal.resources.message_pick_category
import com.lattice.features.journal.resources.message_saved_to
import com.lattice.features.journal.resources.message_saved_to_person
import com.lattice.features.journal.text.text
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/**
 * Where "Save to…" puts the text: a detail category, or the person's gift ideas. A distinct value,
 * never a name: a user category may itself be called "Gift idea".
 */
sealed interface SaveTarget {
    val label: String

    data class Category(val id: Long, val name: String) : SaveTarget {
        override val label: String get() = name
    }

    data object GiftIdea : SaveTarget {
        override val label: String get() = GIFT_IDEA
    }
}

/**
 * What one save is for, so the same write cannot start twice while the first is still running: a
 * "Save to…" sheet's [sentence] for a person, or one card row for a person.
 */
sealed interface SaveRequest {
    data class Sentence(val personId: Long, val sentence: String) : SaveRequest
    data class Suggestion(val personId: Long, val suggestion: GroundedSuggestion) : SaveRequest
}

/** One person's grounded suggestions on the card. */
data class PersonSuggestions(val person: PersonRef, val items: List<GroundedSuggestion>)

/** The Find details card under the people rows. */
sealed interface SuggestionCardState {
    data object Hidden : SuggestionCardState
    data object Loading : SuggestionCardState

    /**
     * [chosen] keeps the target a row had when its save failed and the row was put back (by person
     * id and row), so the row comes back as the user left it.
     */
    data class Ready(
        val perPerson: List<PersonSuggestions>,
        val chosen: Map<Pair<Long, GroundedSuggestion>, SaveTarget> = emptyMap(),
    ) : SuggestionCardState
    data class Failed(val message: UiText) : SuggestionCardState
}

/** Where the on-device model stands for this screen. */
enum class NanoReadiness { UNKNOWN, CHECKING, READY, UNAVAILABLE }

data class EntryUiState(
    val loaded: Boolean = false,
    /** The entry is gone (deleted, or never existed); the screen leaves. */
    val notFound: Boolean = false,
    val entry: TimelineItem? = null,
    /** The entry text split exactly as Find details splits it, so indices match. */
    val sentences: List<String> = emptyList(),
    val zone: TimeZone = TimeZone.UTC,
    /** Lowercase handle to the person's name, for showing tokens as names (as the timeline does). */
    val names: Map<String, String> = emptyMap(),
    /** Person id to the mode written with that "with" contact (null when none); a mention is never a key. */
    val contactModes: Map<Long, ContactMode?> = emptyMap(),
    /** Today, for the title's day part ("Saturday evening" or a date). */
    val today: LocalDate = LocalDate(1970, 1, 1),
    /** "Save to…" choices: the entry's people ("with", then mentioned), then everyone else not archived. */
    val people: List<PersonSummary> = emptyList(),
    /** Visible detail categories, in their order. "Gift idea" is added by the sheet. */
    val categories: List<DetailCategory> = emptyList(),
    /** Run Find details once (route flag, or an edit was just saved), once the read view is resumed. Cleared by [EntryViewModel.suggestHandled]. */
    val suggest: Boolean = false,
    /** Suggestions are on in Settings: "Find details" is shown. Null until the setting is read. */
    val suggestionsEnabled: Boolean? = null,
    val nano: NanoReadiness = NanoReadiness.UNKNOWN,
    val card: SuggestionCardState = SuggestionCardState.Hidden,
    /** Saves still writing; a second save for the same request is refused until its first ends. */
    val savesInFlight: Set<SaveRequest> = emptySet(),
    /** A one-shot snackbar message. */
    val message: UiText? = null,
) {
    /** "Find details" is shown only while suggestions are on. */
    val showFindDetails: Boolean get() = suggestionsEnabled == true

    /** …and it is enabled only once Nano reports ready, for a loaded entry, while no search runs. */
    val canFindDetails: Boolean
        get() = showFindDetails && nano == NanoReadiness.READY && entry != null && card != SuggestionCardState.Loading

    /** The category names the model may pick from: the visible categories, then "Gift idea". */
    val suggestionCategories: List<String> get() = categories.map { it.name } + GIFT_IDEA

    /** The card's save choices: the visible categories, then the gift-idea target. */
    val saveTargets: List<SaveTarget>
        get() = categories.map { SaveTarget.Category(it.id, it.name) } + SaveTarget.GiftIdea
}

/**
 * The target a suggestion starts with: the model's [category] name. "Gift idea" is the gift
 * target (that is what the prompt offers it as); null if the name matches nothing.
 */
internal fun defaultTarget(category: String, targets: List<SaveTarget>): SaveTarget? =
    if (category.equals(GIFT_IDEA, ignoreCase = true)) {
        SaveTarget.GiftIdea
    } else {
        targets.firstOrNull { it is SaveTarget.Category && it.name.equals(category, ignoreCase = true) }
    }

/**
 * The key in the ViewModel's own [SavedStateHandle] recording that the route's `suggest` flag was
 * acted on, so a ViewModel rebuilt for the same back-stack entry (process death, restored back
 * stack) does not run Find details again.
 */
internal const val ROUTE_SUGGEST_HANDLED = "route_suggest_handled"

private val log = Logger.withTag("EntryRead")

/** What a Find details run depends on: the text and who is with or mentioned. */
private data class EntryKey(val text: String, val with: List<Long>, val mentioned: List<Long>)

// Ids sorted by id: the item lists people by name, so renaming someone must not count as a change.
private fun TimelineItem.key() = EntryKey(text, withPeople.map { it.id }.sorted(), mentioned.map { it.id }.sorted())

/** At most this many suggestions are kept per person. */
private const val MAX_PER_PERSON = 3

/** Shown when a search ends with nothing to suggest (no people, or no grounded answer). */
internal val NOTHING_FOUND: UiText = uiText(Res.string.message_nothing_found)

class EntryViewModel(
    private val journal: JournalRepository,
    private val people: PeopleRepository,
    private val memory: PersonMemoryRepository,
    private val clock: AppClock,
    private val suggester: DetailSuggester,
    private val suggestionSettings: SuggestionSettings,
    private val nano: NanoInitializer,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    private val _state = MutableStateFlow(EntryUiState())
    val state: StateFlow<EntryUiState> = _state.asStateFlow()

    private var started = false
    private var findJob: Job? = null
    private var entryId: Long? = null

    /** What the current card (or search) was built from; null when there is none. */
    private var runKey: EntryKey? = null

    /**
     * Bumped whenever the card is replaced or closed (a new search, a dismiss, an entry change).
     * A failed save puts its row back only into the card it came from.
     */
    private var cardGeneration = 0

    private fun setCard(card: SuggestionCardState) {
        cardGeneration++
        _state.update { it.copy(card = card) }
    }

    /**
     * Opens entry [id]. Only the first call counts, so recomposition is harmless. The route's
     * [suggest] counts once per back-stack entry: a rebuilt ViewModel finds it already handled.
     */
    fun open(id: Long, suggest: Boolean) {
        if (started) return
        started = true
        entryId = id
        val routeSuggest = suggest && savedState.get<Boolean>(ROUTE_SUGGEST_HANDLED) != true
        _state.update { it.copy(suggest = routeSuggest, zone = clock.timeZone(), today = clock.today()) }
        viewModelScope.launch {
            // Nano is checked (and prepared) only while suggestions are on.
            // An unreadable setting counts as off here (no Find details); the Suggestions page reports it.
            suggestionSettings.enabled.catch { e ->
                if (e is CancellationException) throw e
                log.w { "suggestion setting unreadable: ${e::class.simpleName}" }
                emit(false)
            }.distinctUntilChanged().collectLatest { on ->
                _state.update { it.copy(suggestionsEnabled = on, nano = if (on) NanoReadiness.CHECKING else NanoReadiness.UNKNOWN) }
                // Turned off: stop a search still running and close the card (Try again included).
                if (!on && (findJob != null || _state.value.card != SuggestionCardState.Hidden)) dismissCard()
                evaluateSuggest()
                if (on) watchNano()
            }
        }
        // Their own collectors, not part of the entry's combine below: a name or contact change must
        // never re-emit an older entry, which would drop a Find details run that read the newer text.
        // The entry is published only once both have arrived, so its text never flashes with handles
        // unrendered ("zoe" before "Zoe") or its People card with "with" before "with · call".
        val namesArrived = CompletableDeferred<Unit>()
        val modesArrived = CompletableDeferred<Unit>()
        viewModelScope.launch {
            journal.handleNames().collect { names ->
                _state.update { it.copy(names = names) }
                namesArrived.complete(Unit)
            }
        }
        viewModelScope.launch {
            journal.contactModes(id).collect { modes ->
                _state.update { it.copy(contactModes = modes) }
                modesArrived.complete(Unit)
            }
        }
        viewModelScope.launch {
            // Follows the entry, so an edit or a delete made in the editor shows on return.
            combine(journal.item(id), people.people(), memory.categories()) { item, everyone, categories ->
                Triple(item, everyone, categories)
            }.collect { (item, everyone, categories) ->
                namesArrived.await()
                modesArrived.await()
                // The names the screen shows (from everyone), set before the state publishes them.
                // A search finishing concurrently publishes its card with a compare-and-set that
                // reads this map inside the update: if this emission's update lands first, the
                // search retries and reads the new names; if the search lands first, this update
                // renames its card.
                if (item != null) currentPeople = everyone.associate { it.id to PersonRef(it.id, it.displayName) }
                // Before the entry is published: whoever sees the changed text also sees the old
                // card gone, and a failed save can no longer put a row back beside it.
                if (item != null) dropCardIfEntryChanged(item)
                _state.update {
                    if (item == null) {
                        it.copy(loaded = true, notFound = true, entry = null)
                    } else {
                        it.copy(
                            loaded = true,
                            notFound = false,
                            entry = item,
                            sentences = splitSentences(item.text),
                            people = orderPeople(item, everyone),
                            categories = categories.filterNot { c -> c.hidden },
                            card = it.card.renamed(),
                        )
                    }
                }
                evaluateSuggest()
            }
        }
    }

    /**
     * The card (or the search in progress, or a save from it) belongs to the text and people it
     * read. If the entry now differs, it is cancelled and hidden, not re-run: an edit save asks again on its own,
     * and any other change is not a request for suggestions.
     */
    private fun dropCardIfEntryChanged(item: TimelineItem) {
        val key = runKey ?: return
        if (item.key() == key) return
        // Even when the card is hidden (its last row is being saved): this bumps the generation,
        // so a failed save cannot put a row for the old text back beside the changed entry.
        findJob?.cancel()
        findJob = null
        runKey = null
        setCard(SuggestionCardState.Hidden)
    }

    /** The entry's people as last observed, by id: the names a card shows. */
    @Volatile private var currentPeople: Map<Long, PersonRef> = emptyMap()

    /** [person] under their current name (a rename after the search read them). */
    private fun current(person: PersonRef): PersonRef = currentPeople[person.id] ?: person

    /**
     * A kept card names each person as they were when the search ran; after a rename it shows
     * the current name. Not a new card: the generation stays, so a pending save still matches.
     * A search still running and a row put back by a failed save take the names from
     * [currentPeople] too. Returns this card itself when no name changed.
     */
    private fun SuggestionCardState.renamed(): SuggestionCardState {
        if (this !is SuggestionCardState.Ready) return this
        val renamed = perPerson.map { group -> group.copy(person = current(group.person)) }
        return if (renamed == perPerson) this else copy(perPerson = renamed)
    }

    private suspend fun watchNano() {
        try {
            nano.initNanoFlow().collect { result ->
                val readiness = when (result) {
                    is NanoInitResult.Success -> NanoReadiness.READY
                    is NanoInitResult.Downloading -> NanoReadiness.CHECKING
                    is NanoInitResult.Failed, NanoInitResult.NotSupported -> NanoReadiness.UNAVAILABLE
                }
                _state.update { it.copy(nano = readiness) }
                evaluateSuggest()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w { "nano init failed: ${e::class.simpleName}" }
            _state.update { it.copy(nano = NanoReadiness.UNAVAILABLE) }
            evaluateSuggest()
        }
    }

    /**
     * Acts on a pending suggest flag once everything needed to decide is known and the read view
     * is on screen: runs Find details when suggestions are on and Nano is ready; otherwise drops
     * the flag (no card, no retry). Off screen the flag waits for [resumeSuggestions].
     */
    private fun evaluateSuggest() {
        val s = _state.value
        if (!s.suggest || !s.loaded || s.entry == null) return
        if (!onScreen) return
        val enabled = s.suggestionsEnabled ?: return
        if (enabled && (s.nano == NanoReadiness.UNKNOWN || s.nano == NanoReadiness.CHECKING)) return
        suggestHandled()
        if (enabled && s.nano == NanoReadiness.READY) findDetails()
    }

    /** Asks for Find details again (after an edit was saved). */
    fun requestSuggest() {
        _state.update { it.copy(suggest = true) }
        evaluateSuggest()
    }

    /** The suggest flag was acted on: clear it here and in the saved state, so it never runs twice. */
    fun suggestHandled() {
        savedState[ROUTE_SUGGEST_HANDLED] = true
        _state.update { it.copy(suggest = false) }
    }

    /**
     * Asks the on-device model for details about the entry's people ("with" first, then
     * mentioned; at most [MAX_PEOPLE]), one person at a time, over the first [MAX_SENTENCES]
     * sentences. Every answer is grounded in those same sentences, minus what the person already
     * has. Nothing is saved here. Leaving the screen cancels it.
     */
    fun findDetails() {
        val id = entryId ?: return
        val s = _state.value
        // Only while suggestions are on and Nano is ready (a stale Try again must not reach the model).
        if (s.entry == null || s.suggestionsEnabled != true || s.nano != NanoReadiness.READY) return
        // Never while the read view is off screen (paused): suggestions only run with Lattice on screen.
        if (!onScreen) return
        val categories = _state.value.suggestionCategories
        findJob?.cancel()
        runKey = null
        setCard(SuggestionCardState.Loading)
        findJob = viewModelScope.launch {
            // Read the row afresh rather than trusting the state: after an edit save, the
            // observed flow may not have re-emitted the edited row yet. The save has committed
            // before the read view is asked again, so this read sees it.
            val entry = journal.item(id).first()
            if (entry == null) {
                setCard(SuggestionCardState.Hidden)
                return@launch
            }
            val key = entry.key()
            runKey = key
            val sentences = splitSentences(entry.text).take(MAX_SENTENCES)
            val persons = (entry.withPeople + entry.mentioned).distinctBy { it.id }.take(MAX_PEOPLE)
            val card = try {
                val grounded = mutableListOf<Triple<PersonRef, List<GroundedSuggestion>, Set<String>>>()
                for (person in persons) {
                    val request = SuggestionRequest(sentences, person.displayName, categories)
                    val raw = suggester.suggest(request)
                    val existing = memory.existingTexts(person.id).getOrThrow()
                    grounded += Triple(person, ground(request, raw, existing = existing, max = MAX_PER_PERSON), existing)
                }
                // Grounded against the raw sentences, then shown (and saved) as the entry shows them: no raw
                // token. The names are read after the model ran, so a handle added meanwhile renders too.
                val names = journal.handleNames().first()
                val found = grounded.mapNotNull { (person, kept, existing) ->
                    val seen = HashSet<String>()
                    val shown = kept
                        .map { it.copy(text = renderTokens(it.text, names).text) }
                        .filter {
                            val key = it.text.trim().lowercase()
                            key !in existing && seen.add(key)
                        }
                    if (shown.isEmpty()) null else PersonSuggestions(person, shown)
                }
                if (found.isEmpty()) SuggestionCardState.Hidden else SuggestionCardState.Ready(found)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never log the entry, the prompt or the answers: only what kind of failure it was.
                val reason = (e as? OnDeviceAiException)?.reason
                log.w { "find details failed: ${reason ?: e::class.simpleName}" }
                SuggestionCardState.Failed((reason ?: OnDeviceAiException.Reason.FAILED).text())
            }
            // The entry changed while the model ran: these suggestions describe text that is gone.
            val stale = journal.item(id).first()?.key() != key
            if (stale) log.d { "find details result dropped: entry changed" }
            runKey = if (stale) null else key
            // A rename while the search ran: the names are read inside the update, so a rename
            // published meanwhile makes it retry with them (see the people collector).
            cardGeneration++
            _state.update { s -> s.copy(card = if (stale) SuggestionCardState.Hidden else card.renamed()) }
            // The card showed "Finding details…": an empty answer must not just vanish.
            // A message still waiting (a failed save, say) matters more and is not replaced.
            if (!stale && card == SuggestionCardState.Hidden) _state.update { it.copy(message = it.message ?: NOTHING_FOUND) }
        }
    }

    /**
     * Saves [suggestion] for [personId] as [text] to [target], then removes its row. The detail's
     * source is this entry. If the write fails, the row comes back with the submitted text and
     * target, but only into the same card: if the card was closed or replaced meanwhile, only
     * the message shows.
     */
    fun saveSuggestion(personId: Long, suggestion: GroundedSuggestion, text: String, target: SaveTarget) {
        val valid = when (target) {
            SaveTarget.GiftIdea -> target

            is SaveTarget.Category -> _state.value.categories.firstOrNull { it.id == target.id }
                ?.let { SaveTarget.Category(it.id, it.name) }
        }
        if (valid == null) {
            _state.update { it.copy(message = uiText(Res.string.message_pick_category)) }
            return
        }
        // Remove the row before the write starts so a second tap on it cannot save it twice; an
        // error puts it back so nothing is lost.
        val group = (_state.value.card as? SuggestionCardState.Ready)?.perPerson
            ?.firstOrNull { it.person.id == personId && suggestion in it.items } ?: return
        if (text.trim().isEmpty()) {
            _state.update { it.copy(message = InputProblem.DETAIL_BLANK.text()) }
            return
        }
        val request = SaveRequest.Suggestion(personId, suggestion)
        if (request in _state.value.savesInFlight) return
        removeRow(personId, suggestion)
        val generation = cardGeneration
        val draft = suggestion.copy(text = text)
        save(request, personId, valid, text) { saved ->
            if (!saved && generation == cardGeneration) restoreRow(group.person, draft, valid)
        }
    }

    private fun restoreRow(saved: PersonRef, row: GroundedSuggestion, target: SaveTarget) = _state.update { s ->
        // A rename while the write ran: the row comes back under the current name.
        val person = current(saved)
        val ready = s.card as? SuggestionCardState.Ready
        val groups = ready?.perPerson.orEmpty()
        val merged = if (groups.any { it.person.id == person.id }) {
            groups.map { if (it.person.id == person.id && row !in it.items) it.copy(items = it.items + row) else it }
        } else {
            groups + PersonSuggestions(person, listOf(row))
        }
        val chosen = ready?.chosen.orEmpty() + ((person.id to row) to target)
        s.copy(card = SuggestionCardState.Ready(merged, chosen))
    }

    /** Drops one row from the card; nothing is saved. */
    fun dismissSuggestion(personId: Long, suggestion: GroundedSuggestion) = removeRow(personId, suggestion)

    /**
     * The read view left the screen (no longer resumed): suggestions only run while Lattice is on
     * screen, so a search still running is cancelled. Its card shows the background message with
     * Try again; nothing restarts on its own. A card that is not searching is left as it is.
     */
    fun stopSuggestions() {
        onScreen = false
        // A request already waiting (for Nano, or for the screen) when it pauses is dropped, not
        // run later. One that arrives while paused (an edit was saved) waits for resumeSuggestions.
        if (_state.value.suggest) suggestHandled()
        val job = findJob ?: return
        if (!job.isActive) return
        // The search publishes its card and then still has a step to run (the "nothing found"
        // message): once the card is out it is left to finish, and only a search still running stops.
        if (_state.value.card !is SuggestionCardState.Loading) return
        job.cancel()
        findJob = null
        runKey = null
        setCard(SuggestionCardState.Failed(OnDeviceAiException.Reason.BACKGROUND_BLOCKED.text()))
    }

    /**
     * The read view is on screen (resumed): Find details and Try again may run, and a request that
     * arrived while it was not (the route flag before the first resume, an edit save) runs now.
     * A search stopped by [stopSuggestions] does not restart on its own.
     */
    fun resumeSuggestions() {
        onScreen = true
        evaluateSuggest()
    }

    /** True only while the read view is resumed: false until the first [resumeSuggestions], and after [stopSuggestions]. */
    private var onScreen = false

    /** Closes the card (and stops a search still running). */
    fun dismissCard() {
        findJob?.cancel()
        findJob = null
        runKey = null
        setCard(SuggestionCardState.Hidden)
    }

    private fun removeRow(personId: Long, suggestion: GroundedSuggestion) = _state.update { s ->
        val card = s.card as? SuggestionCardState.Ready ?: return@update s
        val left = card.perPerson.mapNotNull { p ->
            if (p.person.id != personId) {
                p
            } else {
                p.copy(items = p.items - suggestion).takeIf { it.items.isNotEmpty() }
            }
        }
        val chosen = card.chosen - (personId to suggestion)
        s.copy(card = if (left.isEmpty()) SuggestionCardState.Hidden else SuggestionCardState.Ready(left, chosen))
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    /** Reads today again (the screen calls it on each resume), so the title's day part follows midnight. */
    fun refreshToday() = _state.update { it.copy(today = clock.today()) }

    /**
     * Saves [text] (from the sheet opened on [sentence]) to [personId]: a detail sourced from this
     * entry, or a gift idea. [onResult] says whether it was saved (the sheet stays open, with its
     * draft, until it was). While a save for the same person and sentence is still writing, another
     * is refused (`onResult(false)`), so a reopened sheet cannot write it twice.
     */
    fun saveTo(
        sentence: String,
        personId: Long,
        target: SaveTarget,
        text: String,
        onResult: (saved: Boolean) -> Unit = {},
    ) = save(SaveRequest.Sentence(personId, sentence), personId, target, text, onResult)

    private fun save(
        request: SaveRequest,
        personId: Long,
        target: SaveTarget,
        text: String,
        onResult: (saved: Boolean) -> Unit,
    ) {
        val entry = _state.value.entry ?: return onResult(false)
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(message = InputProblem.DETAIL_BLANK.text()) }
            return onResult(false)
        }
        if (request in _state.value.savesInFlight) return onResult(false)
        _state.update { it.copy(savesInFlight = it.savesInFlight + request) }
        val name = _state.value.people.firstOrNull { it.id == personId }?.displayName
        viewModelScope.launch {
            val result = try {
                when (target) {
                    is SaveTarget.Category -> memory.addDetail(personId, target.id, trimmed, sourceEntryId = entry.id)
                    SaveTarget.GiftIdea -> memory.addGift(personId, trimmed, occasion = null)
                }
            } finally {
                _state.update { it.copy(savesInFlight = it.savesInFlight - request) }
            }
            val message = when (result) {
                is DataResult.Success ->
                    if (name != null) {
                        uiText(Res.string.message_saved_to_person, name, target.label)
                    } else {
                        uiText(Res.string.message_saved_to, target.label)
                    }

                is DataResult.Error -> {
                    log.e { "save to failed: ${result.throwable::class.simpleName}" }
                    result.throwable.refusalText(uiText(Res.string.message_could_not_save))
                }

                DataResult.Loading -> null
            }
            onResult(result is DataResult.Success)
            _state.update { it.copy(message = message) }
        }
    }

    private fun orderPeople(item: TimelineItem, everyone: List<PersonSummary>): List<PersonSummary> {
        val byId = everyone.associateBy { it.id }
        val first = (item.withPeople + item.mentioned).map { it.id }.distinct().mapNotNull { byId[it] }
        val firstIds = first.map { it.id }.toSet()
        val rest = everyone.filter { it.id !in firstIds && !it.archived }.sortedBy { it.displayName.lowercase() }
        return first + rest
    }
}
