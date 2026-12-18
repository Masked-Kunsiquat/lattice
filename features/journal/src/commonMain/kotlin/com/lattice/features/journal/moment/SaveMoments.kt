package com.lattice.features.journal.moment

import co.touchlab.kermit.Logger
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.components.MomentUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

private val log = Logger.withTag("SaveMoment")

/** [at]'s minute of the day rounded to the nearest 5, never past 23:55. */
internal fun roundedMinute(at: LocalDateTime): Int = ((at.hour * 60 + at.minute + 2) / 5 * 5).coerceAtMost(23 * 60 + 55)

/**
 * The save moment's data (#125), shared by the check-in and the editor: the moment for a new entry,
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
     * The moment for entry [entryId], at [at] in the phone's zone. A failed line read shows no line;
     * unreadable reminder settings make no offer. Neither blocks the close.
     */
    suspend fun build(entryId: Long, face: Face?, photo: PhotoRef?, at: Instant): MomentUi {
        val line = (journal.momentLine(entryId) as? DataResult.Success)?.data
        val offer = try {
            !reminders.checkInEnabled.first() && !reminders.checkInOffered.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w(e) { "reminder settings unreadable: no offer" }
            false
        }
        return MomentUi(face, photo, at.toLocalDateTime(clock.timeZone()), line, offer)
    }

    /** "Remind me": the check-in reminder on at [at] rounded to 5 minutes; the offer is answered either way. */
    suspend fun remindMe(at: LocalDateTime) = withContext(NonCancellable) {
        try {
            reminders.setCheckInMinute(roundedMinute(at))
            reminders.setCheckInEnabled(true)
        } catch (e: Exception) {
            log.e(e) { "reminder offer: the check-in reminder could not be turned on" }
        }
        answered()
    }

    /** "Not now" (or Back): never asks again. */
    suspend fun notNow() = withContext(NonCancellable) { answered() }

    private suspend fun answered() {
        try {
            reminders.markCheckInOffered()
        } catch (e: Exception) {
            log.e(e) { "reminder offer: the answer could not be kept" }
        }
    }
}
