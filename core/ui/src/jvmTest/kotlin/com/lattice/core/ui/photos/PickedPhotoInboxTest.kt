package com.lattice.core.ui.photos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class PickedPhotoInboxTest {
    private fun picks(n: Int): List<suspend () -> ByteArray> = List(n) { i -> suspend { byteArrayOf(i.toByte()) } }

    @Test fun aResultWithAReceiverIsDeliveredAtOnce() {
        val inbox = PickedPhotoInbox()
        val got = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register { got += it }
        val p = picks(2)
        inbox.deliver(p)
        assertEquals(1, got.size)
        assertSame(p, got.single())
    }

    @Test fun aResultBeforeAnyReceiverIsHeldAndDeliveredOnceOnRegister() {
        // The activity was recreated while the picker was open: no screen is composed yet.
        val inbox = PickedPhotoInbox()
        val p = picks(3)
        inbox.deliver(p)
        val first = mutableListOf<List<suspend () -> ByteArray>>()
        val unregister = inbox.register { first += it }
        assertEquals(listOf(p), first)
        unregister()
        // Held picks go out once only: a later receiver does not get them again.
        val second = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register { second += it }
        assertEquals(emptyList(), second)
    }

    @Test fun aClearedReceiverGetsNothingLater() {
        val inbox = PickedPhotoInbox()
        val old = mutableListOf<List<suspend () -> ByteArray>>()
        val unregister = inbox.register { old += it }
        unregister()
        val p = picks(1)
        inbox.deliver(p)
        assertEquals(emptyList(), old)
        val fresh = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register { fresh += it }
        assertEquals(listOf(p), fresh)
        inbox.deliver(picks(1))
        assertEquals(2, fresh.size)
        assertEquals(emptyList(), old)
    }

    @Test fun anOldReceiverUnregisteringLateKeepsTheNewOne() {
        // A screen's dispose can run after the next screen registered.
        val inbox = PickedPhotoInbox()
        val unregisterOld = inbox.register { error("old screen must not receive") }
        val fresh = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register { fresh += it }
        unregisterOld()
        inbox.deliver(picks(1))
        assertEquals(1, fresh.size)
    }

    @Test fun nothingPickedIsIgnored() {
        val inbox = PickedPhotoInbox()
        inbox.deliver(emptyList())
        val got = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register { got += it }
        assertEquals(emptyList(), got)
    }

    @Test fun twoResultsWhileNoneIsRegisteredAreHeldTogether() {
        val inbox = PickedPhotoInbox()
        val a = picks(1)
        val b = picks(2)
        inbox.deliver(a)
        inbox.deliver(b)
        val got = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register { got += it }
        assertEquals(listOf(a + b), got)
    }

    /** A screen recreated with the picker open: the held result reaches it once it is composed again; gone, it gets nothing. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aComposedScreenReceivesHeldAndLaterPicks() = runComposeUiTest {
        val inbox = PickedPhotoInbox()
        val picker = PhotoPicker(launch = {}, launchOne = {}, results = inbox)
        val held = picks(2)
        inbox.deliver(held)
        val got = mutableListOf<PickedPhotos>()
        var shown by mutableStateOf(true)
        setContent { if (shown) ReceivePickedPhotos(picker) { got += it } }
        waitForIdle()
        assertEquals(listOf(held), got)
        val later = picks(1)
        inbox.deliver(later)
        assertEquals(listOf(held, later), got)

        shown = false
        waitForIdle()
        inbox.deliver(picks(1))
        assertEquals(2, got.size)
    }
}
