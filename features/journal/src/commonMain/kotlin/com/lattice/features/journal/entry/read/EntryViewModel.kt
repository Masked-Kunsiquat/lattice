package com.lattice.features.journal.entry.read

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.lattice.core.ai.GIFT_IDEA
import com.lattice.core.ai.splitSentences
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

/** Where "Save to…" puts the text: a detail category, or the person's gift ideas. */
sealed interface SaveTarget {
    val label: String

    data class Category(val id: Long, val name: String) : SaveTarget {
        override val label: String get() = name
    }

    data object GiftIdea : SaveTarget {
        override val label: String get() = GIFT_IDEA
    }
}

data class EntryUiState(
    val loaded: Boolean = false,
    /** The entry is gone (deleted, or never existed); the screen leaves. */
    val notFound: Boolean = false,
    val entry: TimelineItem? = null,
    /** The entry text split exactly as Find details splits it, so indices match. */
    val sentences: List<String> = emptyList(),
    val zone: TimeZone = TimeZone.UTC,
    /** "Save to…" choices: the entry's people ("with", then mentioned), then everyone else not archived. */
    val people: List<PersonSummary> = emptyList(),
    /** Visible detail categories, in their order. "Gift idea" is added by the sheet. */
    val categories: List<DetailCategory> = emptyList(),
    /** Run Find details once (route flag, or an edit was just saved). Cleared by [EntryViewModel.suggestHandled]. */
    val suggest: Boolean = false,
    /** Find details needs an on-device suggester; none is wired yet, so it shows disabled. */
    val canFindDetails: Boolean = false,
    /** A one-shot snackbar message. */
    val message: String? = null,
)

private val log = Logger.withTag("EntryRead")

class EntryViewModel(
    private val journal: JournalRepository,
    private val people: PeopleRepository,
    private val memory: PersonMemoryRepository,
    private val clock: AppClock,
) : ViewModel() {

    private val _state = MutableStateFlow(EntryUiState())
    val state: StateFlow<EntryUiState> = _state.asStateFlow()

    private var started = false

    /** Opens entry [id]. Only the first call counts, so recomposition is harmless. */
    fun open(id: Long, suggest: Boolean) {
        if (started) return
        started = true
        _state.update { it.copy(suggest = suggest, zone = clock.timeZone()) }
        viewModelScope.launch {
            // Follows the entry, so an edit or a delete made in the editor shows on return.
            combine(journal.item(id), people.people(), memory.categories()) { item, everyone, categories ->
                Triple(item, everyone, categories)
            }.collect { (item, everyone, categories) ->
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
                        )
                    }
                }
            }
        }
    }

    /** Asks for Find details again (after an edit was saved). */
    fun requestSuggest() = _state.update { it.copy(suggest = true) }

    fun suggestHandled() = _state.update { it.copy(suggest = false) }

    fun messageShown() = _state.update { it.copy(message = null) }

    /** Saves [text] to [personId]: a detail sourced from this entry, or a gift idea. */
    fun saveTo(personId: Long, target: SaveTarget, text: String) {
        val entry = _state.value.entry ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(message = "Write something to remember.") }
            return
        }
        val name = _state.value.people.firstOrNull { it.id == personId }?.displayName
        viewModelScope.launch {
            val result = when (target) {
                is SaveTarget.Category -> memory.addDetail(personId, target.id, trimmed, sourceEntryId = entry.id)
                SaveTarget.GiftIdea -> memory.addGift(personId, trimmed, occasion = null)
            }
            val message = when (result) {
                is DataResult.Success -> if (name != null) "Saved to $name · ${target.label}" else "Saved to ${target.label}"
                is DataResult.Error -> {
                    log.e(result.throwable) { "save to failed" }
                    (result.throwable as? AppError.ValidationError.InvalidInput)?.message ?: "Couldn't save. Please try again."
                }
                DataResult.Loading -> null
            }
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
