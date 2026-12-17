package com.lattice.core.data.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class CausesTest {
    @Test fun findsAWrappedCauseAndStopsOnACycle() {
        val refused = AppError.ValidationError.Refused(InputProblem.LINK_TO_SELF)
        assertSame(refused, AppError.DatabaseError.QueryError(refused).findCause<AppError.ValidationError.Refused>())
        assertSame(refused, refused.findCause<AppError.ValidationError.Refused>())

        val a = IllegalStateException("a")
        val b = IllegalStateException("b", a)
        a.initCause(b)
        assertNull(b.findCause<AppError.ValidationError.Refused>())
        assertEquals("b", b.findCause<IllegalStateException>()?.message)
    }
}
