package com.lattice.features.journal.moment

import co.touchlab.kermit.Logger
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.settings.ReminderScheduleException
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.components.MomentUi
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime

private val log = Logger.withTag("SaveMoment")

/** [at]'s minute of the day rounded to the nearest 5, never past 23:55. */
internal fun roundedMinute(at: LocalDateTime): Int = ((at.hour * 60 + at.minute + 2) / 5 * 5).coerceAtMost(23 * 60 + 55)

/**
 * The save moment's data (#125), shared by the entry form and the composer: the moment for a new entry,
 * and the answers to the once-only check-in reminder offer. The answers finish even if the form
 * closes meanwhile (the moment ends as they are given).
 */
class SaveMoments(
    private val journal: JournalRepository,
    private val reminders: ReminderSettings,
    private val clock: AppClock,
) {
    fun today(): LocalDate = clock.today()

    /**
     * The moment for entry [entryId], at the time it was stored with ([at] if that can't be read),
     * in the phone's zone. A failed line read shows no line; unreadable reminder settings make no
     * offer. Neither blocks the close.
     */
    suspend fun build(entryId: Long, face: Face?, photo: PhotoRef?, at: Instant): MomentUi {
        val savedAt = clock.now()
        val stored = try {
            journal.item(entryId).first()?.occurredAt
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w { "stored time unreadable: the save's own time is used (${e::class.simpleName})" }
            null
        }
        val line = (journal.momentLine(entryId) as? DataResult.Success)?.data
        val offer = try {
            !reminders.checkInEnabled.first() && !reminders.checkInOffered.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w { "reminder settings unreadable: no offer (${e::class.simpleName})" }
            false
        }
        val zone = clock.timeZone()
        return MomentUi(face, photo, (stored ?: at).toLocalDateTime(zone), line, offer, savedAt = savedAt.toLocalDateTime(zone))
    }

    /**
     * "Remind me": the check-in reminder on at [moment]'s save time ([MomentUi.savedAt]: never a
     * backdated entry's time, nor when the answer came), rounded to 5 minutes, and the offer
     * answered. A [ReminderScheduleException] means the value was kept and only the reschedule
     * failed, so it carries on; a minute that was not kept leaves the reminder off and the offer
     * unanswered, so it comes back.
     */
    suspend fun remindMe(moment: MomentUi) = withContext(NonCancellable) {
        if (!attempt("minute") { reminders.setCheckInMinute(roundedMinute(moment.savedAt)) }) return@withContext
        attempt("enable") { reminders.setCheckInEnabled(true) }
        answered()
    }

    /** True when [block]'s value was kept (a reschedule failure after it was kept counts). */
    private suspend fun attempt(what: String, block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: ReminderScheduleException) {
        log.e { "reminder offer: $what kept, the reschedule failed (${e::class.simpleName})" }
        true
    } catch (e: Exception) {
        log.e { "reminder offer: $what failed (${e::class.simpleName})" }
        false
    }

    /** "Not now" (or Back): never asks again. */
    suspend fun notNow() = withContext(NonCancellable) { answered() }

    private suspend fun answered() {
        try {
            reminders.markCheckInOffered()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.e { "reminder offer: the answer could not be kept (${e::class.simpleName})" }
        }
    }
}
