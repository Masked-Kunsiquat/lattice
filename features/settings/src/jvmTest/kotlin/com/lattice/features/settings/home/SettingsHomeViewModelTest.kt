package com.lattice.features.settings.home

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.testing.InMemoryAppearanceSettings
import com.lattice.core.data.testing.InMemoryReminderSettings
import com.lattice.core.data.testing.InMemorySuggestionSettings
import com.lattice.features.settings.AppInfo
import com.lattice.features.settings.AutoBackupSettings
import com.lattice.features.settings.BackupSummary
import com.lattice.features.settings.FakeAutoBackupSettings
import com.lattice.features.settings.MovableClock
import com.lattice.features.settings.TestViewModels
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate

/** The Settings home's live subtitles (#168): each part on its own, read again on resume. */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsHomeViewModelTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z")
    private val clock = MovableClock(now)
    private val folder = "content://tree/invented"
    private lateinit var db: LatticeDatabase
    private lateinit var trackers: TrackerRepository
    private lateinit var relationships: RelationshipRepository
    private lateinit var memory: PersonMemoryRepository
    private val reminders = InMemoryReminderSettings()
    private val suggestions = InMemorySuggestionSettings()
    private val appearance = InMemoryAppearanceSettings()
    private val backups = FakeAutoBackupSettings()
    private val scope = CoroutineScope(SupervisorJob())
    private val vms = TestViewModels()

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        trackers = TrackerRepository(db)
        relationships = RelationshipRepository(db)
        memory = PersonMemoryRepository(db, clock)
    }

    @AfterTest fun tearDown() {
        vms.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun vm(
        reminderSettings: ReminderSettings = reminders,
        backupSettings: AutoBackupSettings? = backups,
        appInfo: AppInfo? = null,
        appearanceSettings: AppearanceSettings? = appearance,
    ) = vms.track(
        SettingsHomeViewModel(trackers, relationships, memory, reminderSettings, suggestions, backupSettings, appInfo, appearanceSettings, clock),
    ).also { it.state.onEach { }.launchIn(scope) }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun SettingsHomeViewModel.awaitState(test: (SettingsHomeUiState) -> Boolean) = await { state.first(test) }

    /** The mood faces row says the style in use, follows a change, and has nothing to say where the choice isn't stored (#132). */
    @Test fun theFacesRowNamesTheStyle() {
        val vm = vm()
        assertEquals(MoodFaceStyle.SHAPES, vm.awaitState { it.moodFaces != null }.moodFaces)
        await { appearance.setMoodFaces(MoodFaceStyle.LINE) }
        vm.awaitState { it.moodFaces == MoodFaceStyle.LINE }
        assertNull(vm(appearanceSettings = null).awaitState { it.boardCount != null }.moodFaces)
    }

    @Test fun anUnreadableFacesSettingLeavesTheOtherRowsLive() {
        val broken = object : AppearanceSettings by InMemoryAppearanceSettings() {
            override val moodFaces: Flow<MoodFaceStyle> = flow { throw java.io.IOException("unreadable") }
            override suspend fun setMoodFaces(style: MoodFaceStyle) = Unit
        }
        val vm = vm(appearanceSettings = broken)
        vm.awaitState { it.boardCount != null }
        assertNull(vm.state.value.moodFaces)
    }

    @Test fun theBoardCount() {
        val vm = vm()
        val seeded = await { trackers.board().first() }.size
        vm.awaitState { it.boardCount == seeded }
        await { trackers.upsert(TrackerEntity(tag = "sauna", label = "Sauna", emoji = "🧖", kind = TrackerKind.TOGGLE, onBoard = true, boardOrder = 99)) }
        vm.awaitState { it.boardCount == seeded + 1 }
    }

    @Test fun theFirstThreeLabelsAndMore() {
        val vm = vm()
        vm.awaitState { it.labels == LabelsSummary(listOf("Family", "Friend", "Work"), more = false) }
        await { relationships.addLabel("Neighbour") }
        vm.awaitState { it.labels == LabelsSummary(listOf("Family", "Friend", "Work"), more = true) }
    }

    @Test fun categoriesCountOnlyShownOnes() {
        val vm = vm()
        val all = await { memory.categories().first() }
        vm.awaitState { it.categoryCount == all.size }
        await { memory.setCategoryHidden(all.first().id, true) }
        vm.awaitState { it.categoryCount == all.size - 1 }
    }

    @Test fun remindersBothOff() {
        val vm = vm()
        assertEquals(RemindersSummary(null, null, null), vm.awaitState { it.reminders != null }.reminders)
    }

    @Test fun digestOnCheckInOff() {
        await {
            reminders.setDigestEnabled(true)
            reminders.setDigestMinute(1140)
        }
        val vm = vm()
        assertEquals(RemindersSummary(1140, null, null), vm.awaitState { it.reminders != null }.reminders)
    }

    @Test fun digestPausedAndCheckInOn() {
        await {
            reminders.setDigestEnabled(true)
            reminders.pauseDigest(LocalDate(2026, 12, 29))
            reminders.setCheckInEnabled(true)
            reminders.setCheckInMinute(1260)
        }
        val vm = vm()
        assertEquals(RemindersSummary(1140, LocalDate(2026, 12, 29), 1260), vm.awaitState { it.reminders != null }.reminders)
    }

    /** A pause stored while the digest is off is not shown: the digest's part says "off". */
    @Test fun aPauseWithTheDigestOffIsNotShown() {
        await { reminders.pauseDigest(LocalDate(2026, 12, 29)) }
        val vm = vm()
        assertEquals(RemindersSummary(null, null, null), vm.awaitState { it.reminders != null }.reminders)
    }

    @Test fun aPauseThatEndedIsNotShown() {
        await {
            reminders.setDigestEnabled(true)
            reminders.pauseDigest(LocalDate(2026, 12, 25))
        }
        val vm = vm()
        vm.awaitState { it.reminders?.pausedUntil == LocalDate(2026, 12, 25) }
        clock.instant = now + 2.days
        vm.refresh()
        val state = vm.awaitState { it.today == LocalDate(2026, 12, 26) }
        assertNull(state.reminders?.pausedUntil)
        assertEquals(1140, state.reminders?.digestMinute)
    }

    @Test fun suggestionsOnAndOff() {
        val vm = vm()
        vm.awaitState { it.suggestionsOn == false }
        await { suggestions.setEnabled(true) }
        vm.awaitState { it.suggestionsOn == true }
    }

    @Test fun unboundBackupsAreNull() {
        val vm = vm(backupSettings = null)
        vm.awaitState { it.suggestionsOn != null && it.reminders != null }
        vm.refresh()
        assertNull(vm.awaitState { it.suggestionsOn != null }.backup)
    }

    @Test fun refreshRechecksTheBackupState() {
        backups.simulateFolder(folder, now - 30.days)
        backups.simulateBackup(now - 2.days)
        val vm = vm()
        vm.awaitState { (it.backup as? BackupSummary.Ok)?.lastBackup?.date == LocalDate(2026, 12, 22) }
        clock.instant = now + 2.days
        vm.refresh()
        vm.awaitState { it.backup is BackupSummary.Stopped }
    }

    /** As the route's recheck did: a read that failed is tried again on the next resume. */
    @Test fun aFailedBackupReadIsRetriedOnRefresh() {
        backups.simulateFolder(folder, now - 1.days)
        backups.failReads = true
        val vm = vm()
        vm.awaitState { it.suggestionsOn != null }
        assertNull(vm.state.value.backup)
        backups.failReads = false
        vm.refresh()
        vm.awaitState { it.backup == BackupSummary.FirstSoon }
    }

    @Test fun anUnreadableSettingKeepsItsStaticSubtitle() {
        val unreadable = object : ReminderSettings by reminders {
            override val digestEnabled: Flow<Boolean> = flow { throw IllegalStateException("unreadable") }
        }
        val vm = vm(reminderSettings = unreadable)
        vm.awaitState { it.suggestionsOn == false }
        await { suggestions.setEnabled(true) }
        val state = vm.awaitState { it.suggestionsOn == true && it.boardCount != null }
        assertNull(state.reminders)
    }

    @Test fun theVersionComesFromAppInfo() {
        val bound = vm(
            appInfo = object : AppInfo {
                override val versionName = "0.4.0-test"
            },
        )
        assertEquals("0.4.0-test", bound.state.value.version)
        assertNull(vm(appInfo = null).state.value.version)
    }

    /** CodeRabbit on #179: a part whose first read never comes doesn't hold back the other rows. */
    @Test fun aSlowFirstReadHoldsBackOnlyItsOwnRow() {
        val v = vm(backupSettings = NeverReadBackups(backups))
        val seeded = await { trackers.board().first() }.size
        val state = await { v.state.first { it.boardCount != null && it.suggestionsOn != null } }
        assertEquals(seeded, state.boardCount)
        assertNull(state.backup)
    }
}

/** Backup settings whose folder is never read, as a stalled first DataStore read would be. */
private class NeverReadBackups(inner: AutoBackupSettings) : AutoBackupSettings by inner {
    override val folderUri: Flow<String?> = flow { awaitCancellation() }
}
