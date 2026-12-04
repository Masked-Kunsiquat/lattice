package com.lattice.features.journal

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavOptionsTest {
    @Test fun checkInOpensSingleTop() {
        assertTrue(checkInNavOptions().shouldLaunchSingleTop())
    }

    @Test fun secondCheckInRequestIsIgnoredWhileOneIsOnTop() {
        assertFalse(shouldNavigateToCheckIn(checkInOnTop = true))
        assertTrue(shouldNavigateToCheckIn(checkInOnTop = false))
    }
}
