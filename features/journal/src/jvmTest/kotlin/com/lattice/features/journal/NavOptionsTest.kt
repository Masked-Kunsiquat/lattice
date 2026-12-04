package com.lattice.features.journal

import kotlin.test.Test
import kotlin.test.assertTrue

class NavOptionsTest {
    @Test fun checkInOpensSingleTop() {
        assertTrue(checkInNavOptions().shouldLaunchSingleTop())
    }
}
