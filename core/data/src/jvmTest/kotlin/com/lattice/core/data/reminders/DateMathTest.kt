package com.lattice.core.data.reminders

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DateMathTest {
    private fun next(month: Int, day: Int, year: Int?, yearly: Boolean, today: String) =
        DateMath.nextOccurrence(month, day, year, yearly, LocalDate.parse(today))

    @Test fun yearlyLaterThisYear() = assertEquals(LocalDate(2027, 3, 14), next(3, 14, null, true, "2026-12-04"))
    @Test fun yearlyToday() = assertEquals(LocalDate(2026, 12, 4), next(12, 4, null, true, "2026-12-04"))
    @Test fun feb29InNonLeapYearIsFeb28() = assertEquals(LocalDate(2027, 2, 28), next(2, 29, null, true, "2027-01-10"))
    @Test fun feb29InLeapYear() = assertEquals(LocalDate(2028, 2, 29), next(2, 29, null, true, "2027-03-01"))
    @Test fun onceInPastIsNull() = assertNull(next(3, 14, 2020, false, "2026-12-04"))
    @Test fun onceInFutureIsThatDate() = assertEquals(LocalDate(2027, 5, 1), next(5, 1, 2027, false, "2026-12-04"))
    @Test fun acrossYearEnd() = assertEquals(LocalDate(2027, 1, 1), next(1, 1, null, true, "2026-12-30"))

    @Test fun defaultHeadsUpBirthdayIs3OthersZero() {
        assertEquals(3, DateMath.defaultHeadsUp("Birthday"))
        assertEquals(3, DateMath.defaultHeadsUp("  birthday "))
        assertEquals(0, DateMath.defaultHeadsUp("Anniversary"))
        assertEquals(true, DateMath.isBirthday(" BIRTHDAY"))
    }

    @Test fun nextOccurrenceNeverThrowsForInvalidInput() {
        assertNull(next(2, 30, null, true, "2026-12-04"))
        assertNull(next(13, 1, null, true, "2026-12-04"))
        assertNull(next(5, 1, null, false, "2026-12-04"))
    }

    @Test fun dateProblemMonthRange() {
        assertNotNull(DateMath.dateProblem(0, 1, null, true, null))
        assertNotNull(DateMath.dateProblem(13, 1, null, true, null))
    }

    @Test fun dateProblemDayMustFitTheMonth() {
        assertNotNull(DateMath.dateProblem(2, 30, null, true, null))
        assertNotNull(DateMath.dateProblem(4, 31, null, true, null))
        assertNotNull(DateMath.dateProblem(1, 0, null, true, null))
        assertNull(DateMath.dateProblem(1, 31, null, true, null))
    }

    @Test fun dateProblemFeb29() {
        assertNull(DateMath.dateProblem(2, 29, null, true, null))
        assertNull(DateMath.dateProblem(2, 29, 2000, true, null))
        assertNotNull(DateMath.dateProblem(2, 29, 2027, true, null))
        assertNotNull(DateMath.dateProblem(2, 29, 1900, false, null))
    }

    @Test fun dateProblemOnceNeedsYear() {
        assertNotNull(DateMath.dateProblem(3, 14, null, false, null))
        assertNull(DateMath.dateProblem(3, 14, 2026, false, null))
    }

    @Test fun dateProblemHeadsUpRange() {
        assertNull(DateMath.dateProblem(3, 14, null, true, null))
        assertNull(DateMath.dateProblem(3, 14, null, true, 0))
        assertNull(DateMath.dateProblem(3, 14, null, true, 30))
        assertNotNull(DateMath.dateProblem(3, 14, null, true, 31))
        assertNotNull(DateMath.dateProblem(3, 14, null, true, -1))
    }

    @Test fun dateProblemYearRange() {
        assertNotNull(DateMath.dateProblem(3, 14, 0, true, null))
        assertNotNull(DateMath.dateProblem(3, 14, 100000, true, null))
    }
}
