package com.lattice.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PendingPickTest {
    @Test fun deliversOnce() {
        val got = mutableListOf<String>()
        val pick = PendingPick<String>()
        pick.expect { got += it }
        pick.deliver("a")
        pick.deliver("b")
        assertEquals(listOf("a"), got)
    }

    @Test fun cancelClears() {
        val got = mutableListOf<String>()
        val pick = PendingPick<String>()
        pick.expect { got += it }
        pick.deliver(null)
        pick.deliver("a")
        assertEquals(emptyList<String>(), got)
    }

    @Test fun newExpectReplacesOld() {
        val first = mutableListOf<String>()
        val second = mutableListOf<String>()
        val pick = PendingPick<String>()
        pick.expect { first += it }
        pick.expect { second += it }
        pick.deliver("a")
        assertEquals(emptyList<String>(), first)
        assertEquals(listOf("a"), second)
    }
}
