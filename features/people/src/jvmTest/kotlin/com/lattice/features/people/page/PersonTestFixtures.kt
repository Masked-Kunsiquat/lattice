package com.lattice.features.people.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.PersonHandleEntity
import com.lattice.core.data.insights.PersonLine
import com.lattice.core.data.model.CategoryDetails
import com.lattice.core.data.model.Detail
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.model.Gift
import com.lattice.core.data.model.PersonDate
import com.lattice.core.data.model.PersonDateView
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.model.PersonMemory
import com.lattice.core.data.model.PersonPage
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.model.Relationships
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.repository.StayInTouchView
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.ui.components.LocalPersonPhotos
import com.lattice.core.ui.photos.LocalPhotoPicker
import com.lattice.core.ui.photos.PhotoPicker
import com.lattice.core.ui.photos.createPhotoImageLoader
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.people.DialogSaves
import com.lattice.features.people.PersonUiState
import kotlin.time.Instant
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import org.koin.compose.KoinApplication
import org.koin.dsl.module

// Shared by the person-page UI tests: a hand-built state and a recording PersonActions.

internal val TODAY = LocalDate(2026, 12, 4)
internal val T0 = Instant.parse("2026-12-04T12:00:00Z")
internal val NOTES = DetailCategory(1, "Notes", "notes", 0, false)
internal val LIKES = DetailCategory(2, "Likes", "likes", 1, false)
internal val DISLIKES = DetailCategory(3, "Dislikes", "dislikes", 2, false)
internal val FAMILY = RelationshipLabel(1, "Family", "family", 0)
internal val FRIEND = RelationshipLabel(2, "Friend", "friend", 1)
internal val WORK = RelationshipLabel(3, "Work", "work", 2)

internal fun detail(id: Long, categoryId: Long, text: String, sourceEntryId: Long? = null, sourceDate: LocalDate? = null) =
    Detail(id, 1, categoryId, text, sourceEntryId, sourceDate, T0, T0)

internal fun gift(id: Long, text: String, status: GiftStatus, occasion: String? = null) =
    Gift(id, 1, text, occasion, status, null, null)

/** A check-in with the person on [date]: the With them history the tiles count. */
internal fun withEntry(id: Long, date: LocalDate, text: String = "") =
    TimelineItem(id, EntryKind.CHECKIN, T0, date, null, text, emptyList(), emptyList(), emptyList())

/** [n] entries, newest first, ids 1..n, each reading "<prefix> <id>". */
internal fun entries(n: Int, prefix: String = "Entry") =
    (1..n).map { withEntry(it.toLong(), LocalDate(2026, 12, 4).minus(DatePeriod(days = it)), "$prefix $it") }

internal fun summary(id: Long, name: String) = PersonSummary(id, name, name.lowercase(), null, false)

internal fun state(
    dates: List<PersonDateView> = emptyList(),
    categories: List<CategoryDetails> = listOf(CategoryDetails(NOTES, emptyList()), CategoryDetails(LIKES, emptyList())),
    openGifts: List<Gift> = emptyList(),
    giftHistory: List<Gift> = emptyList(),
    labels: List<RelationshipLabel> = emptyList(),
    links: List<PersonLinkView> = emptyList(),
    stayInTouch: StayInTouchView? = null,
    allLabels: List<RelationshipLabel> = listOf(FAMILY, FRIEND, WORK),
    others: List<PersonSummary> = emptyList(),
    withHistory: List<TimelineItem> = emptyList(),
    lastWith: LocalDate? = null,
    mentionedIn: List<TimelineItem> = emptyList(),
) = PersonUiState(
    page = PersonPage(
        person = PersonEntity(id = 1, displayName = "Sam", createdAt = T0.toEpochMilliseconds()),
        handles = listOf(PersonHandleEntity(personId = 1, handle = "sam", isPrimary = true)),
        withHistory = withHistory,
        mentionedIn = mentionedIn,
        lastWith = lastWith,
    ),
    memory = PersonMemory(dates, categories, openGifts, giftHistory),
    relationships = Relationships(labels, links),
    stayInTouch = stayInTouch,
    allLabels = allLabels,
    others = others,
    loaded = true,
)

internal val BIRTHDAY = PersonDateView(PersonDate(1, 1, "Birthday", 3, 14, 1990, true, 3), LocalDate(2027, 3, 14), 100, 37)

/** Records every call; [givenBefore] answers with [given]. Relationship and touch actions succeed. */
internal class RecordingActions(private val given: List<String> = emptyList()) : PersonActions {
    val calls = mutableListOf<String>()
    override fun save(name: String, handle: String, onDone: (Boolean) -> Unit) {
        calls += "save($name,$handle)"
    }
    override fun clearEditError() {}
    override fun setArchived(archived: Boolean) {
        calls += "setArchived($archived)"
    }
    override fun delete() {
        calls += "delete"
    }
    override fun addDetail(categoryId: Long, text: String, onDone: (Boolean) -> Unit) {
        calls += "addDetail($categoryId,$text)"
    }
    override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
        calls += "editDetail($id,$text,$categoryId)"
    }
    override fun deleteDetail(id: Long) {
        calls += "deleteDetail($id)"
    }
    override fun addDate(label: String, month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?, onDone: (Boolean) -> Unit) {
        calls += "addDate($label,$month,$day,$year,$repeatsYearly,$headsUpDays)"
    }
    override fun editDate(id: Long, label: String, month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?, onDone: (Boolean) -> Unit) {
        calls += "editDate($id)"
    }
    override fun deleteDate(id: Long) {
        calls += "deleteDate($id)"
    }
    override fun addGift(text: String, occasion: String?, onDone: (Boolean) -> Unit) {
        calls += "addGift($text,$occasion)"
    }
    override fun editGift(id: Long, text: String, occasion: String?, status: GiftStatus, boughtOn: LocalDate?, givenOn: LocalDate?, onDone: (Boolean) -> Unit) {
        calls += "editGift($id)"
    }
    override fun setGiftStatus(id: Long, status: GiftStatus) {
        calls += "setGiftStatus($id,$status)"
    }
    override fun setGiftDate(id: Long, boughtOn: LocalDate?, givenOn: LocalDate?) {
        calls += "setGiftDate($id)"
    }
    override fun deleteGift(id: Long) {
        calls += "deleteGift($id)"
    }
    override suspend fun givenBefore(): List<String> = given
    override fun setLabels(labelIds: Set<Long>, onDone: (Boolean) -> Unit) {
        calls += "setLabels(${labelIds.sorted()})"
        onDone(true)
    }
    override fun link(otherId: Long, otherIs: String, personIsToOther: String, onDone: (Boolean) -> Unit) {
        calls += "link($otherId,$otherIs,$personIsToOther)"
        onDone(true)
    }
    override fun editLink(linkId: Long, otherIs: String, personIsToOther: String, onDone: (Boolean) -> Unit) {
        calls += "editLink($linkId,$otherIs,$personIsToOther)"
        onDone(true)
    }
    override fun unlink(linkId: Long) {
        calls += "unlink($linkId)"
    }
    override fun setStayInTouch(weeks: Int?, onDone: (Boolean) -> Unit) {
        calls += "setStayInTouch($weeks)"
        onDone(true)
    }
}

/**
 * Shows [PersonContent]. [tall] lays the page out 2400dp high so the lazy list composes every
 * section; nodes below the 768px test window can then be measured but not clicked.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.showPerson(
    state: PersonUiState,
    actions: PersonActions = RecordingActions(),
    openedEntries: MutableList<Long> = mutableListOf(),
    openedPeople: MutableList<Long> = mutableListOf(),
    managed: MutableList<String> = mutableListOf(),
    tall: Boolean = false,
    recreation: Recreation? = null,
    // Outside the composition, like the ViewModel's: it outlives a recreation.
    dialogSaves: DialogSaves = DialogSaves(),
    moodLine: PersonLine = PersonLine.None,
    searched: MutableList<SearchFilter> = mutableListOf(),
    // The ViewModel's message, as state a test can set (a failed save) and the page clears.
    message: MutableState<UiText?> = mutableStateOf(null),
    // The person's photo (#128), the platform picker (null: none) and what the page did with them.
    photo: MutableState<PhotoRef?> = mutableStateOf(null),
    picker: PhotoPicker? = null,
    photoEvents: MutableList<String> = mutableListOf(),
) {
    setContent {
        val photos = PhotoSetup(photo, picker, photoEvents)
        recreation?.Host { PersonPage(state, actions, openedEntries, openedPeople, managed, tall, dialogSaves, moodLine, searched, message, photos) }
            ?: PersonPage(state, actions, openedEntries, openedPeople, managed, tall, dialogSaves, moodLine, searched, message, photos)
    }
}

internal class PhotoSetup(val photo: MutableState<PhotoRef?>, val picker: PhotoPicker?, val events: MutableList<String>)

/**
 * Saves and restores saveable state as an Activity recreation (rotation) does.
 * `StateRestorationTester` is not implemented on desktop (it throws NotImplementedError), so this
 * removes the content, swaps in a [SaveableStateRegistry] restored from the saved values and
 * composes the content again at the same place (same keys, so the restored values are found).
 */
@OptIn(ExperimentalTestApi::class)
internal class Recreation {
    private var registry by mutableStateOf(SaveableStateRegistry(null) { true })
    private var shown by mutableStateOf(true)

    @Composable
    fun Host(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
            if (shown) content()
        }
    }

    fun recreate(test: ComposeUiTest) {
        val saved = test.runOnIdle { registry.performSave() }
        shown = false
        test.waitForIdle()
        registry = SaveableStateRegistry(saved) { true }
        shown = true
        test.waitForIdle()
    }
}

@Composable
private fun PersonPage(
    state: PersonUiState,
    actions: PersonActions,
    openedEntries: MutableList<Long>,
    openedPeople: MutableList<Long>,
    managed: MutableList<String>,
    tall: Boolean,
    dialogSaves: DialogSaves,
    moodLine: PersonLine,
    searched: MutableList<SearchFilter>,
    message: MutableState<UiText?>,
    photos: PhotoSetup,
) {
    val loader = remember { createPhotoImageLoader(PlatformContext.INSTANCE, InMemoryPhotoStore()) }
    KoinApplication(application = { modules(module { single<ImageLoader> { loader } }) }) {
        CompositionLocalProvider(
            LocalPersonPhotos provides (photos.photo.value?.let { mapOf(1L to it) } ?: emptyMap()),
            LocalPhotoPicker provides photos.picker,
        ) {
            LatticeTheme {
                Box(if (tall) Modifier.wrapContentHeight(Alignment.Top, unbounded = true).requiredHeight(2400.dp) else Modifier) {
                    PersonContent(
                        state = state,
                        actions = actions,
                        today = TODAY,
                        editError = null,
                        message = message.value,
                        onMessageShown = { message.value = null },
                        onOpenEntry = { openedEntries += it },
                        onOpenPerson = { openedPeople += it },
                        onBack = {},
                        onManageLabels = { managed += "labels" },
                        onManageCategories = { managed += "categories" },
                        dialogSaves = dialogSaves,
                        moodLine = moodLine,
                        onSearch = { searched += it },
                        onViewPhoto = { photos.events += "view" },
                        onRemovePhoto = { photos.events += "remove" },
                    )
                }
            }
        }
    }
}
