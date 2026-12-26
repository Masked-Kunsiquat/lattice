package com.lattice.core.ui.photos

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

private const val ME = "me"

class PickedPhotoInboxTest {
    private fun picks(n: Int): List<suspend () -> ByteArray> = List(n) { i -> suspend { byteArrayOf(i.toByte()) } }

    @Test fun aResultWithAReceiverIsDeliveredAtOnce() {
        val inbox = PickedPhotoInbox()
        val got = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register(ME) { got += it }
        val p = picks(2)
        inbox.deliver(ME, p)
        assertEquals(1, got.size)
        assertSame(p, got.single())
    }

    @Test fun aResultBeforeAnyReceiverIsHeldAndDeliveredOnceOnRegister() {
        // The activity was recreated while the picker was open: no screen is composed yet.
        val inbox = PickedPhotoInbox()
        val p = picks(3)
        inbox.deliver(ME, p)
        val first = mutableListOf<List<suspend () -> ByteArray>>()
        val unregister = inbox.register(ME) { first += it }
        assertEquals(listOf(p), first)
        unregister()
        // Held picks go out once only: a later receiver does not get them again.
        val second = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register(ME) { second += it }
        assertEquals(emptyList(), second)
    }

    @Test fun aClearedReceiverGetsNothingLater() {
        val inbox = PickedPhotoInbox()
        val old = mutableListOf<List<suspend () -> ByteArray>>()
        val unregister = inbox.register(ME) { old += it }
        unregister()
        val p = picks(1)
        inbox.deliver(ME, p)
        assertEquals(emptyList(), old)
        val fresh = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register(ME) { fresh += it }
        assertEquals(listOf(p), fresh)
        inbox.deliver(ME, picks(1))
        assertEquals(2, fresh.size)
        assertEquals(emptyList(), old)
    }

    @Test fun anOldReceiverUnregisteringLateKeepsTheNewOne() {
        // A screen's dispose can run after the next screen registered.
        val inbox = PickedPhotoInbox()
        val unregisterOld = inbox.register(ME) { error("old screen must not receive") }
        val fresh = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register(ME) { fresh += it }
        unregisterOld()
        inbox.deliver(ME, picks(1))
        assertEquals(1, fresh.size)
    }

    @Test fun nothingPickedIsIgnored() {
        val inbox = PickedPhotoInbox()
        inbox.deliver(ME, emptyList())
        val got = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register(ME) { got += it }
        assertEquals(emptyList(), got)
    }

    @Test fun twoResultsWhileNoneIsRegisteredAreHeldTogether() {
        val inbox = PickedPhotoInbox()
        val a = picks(1)
        val b = picks(2)
        inbox.deliver(ME, a)
        inbox.deliver(ME, b)
        val got = mutableListOf<List<suspend () -> ByteArray>>()
        inbox.register(ME) { got += it }
        assertEquals(listOf(a + b), got)
    }

    /** The photo picked for a person must not end up in the check-in opened meanwhile (#194). */
    @Test fun anotherScreenNeverGetsIt() {
        val inbox = PickedPhotoInbox()
        val mine = mutableListOf<PickedPhotos>()
        val theirs = mutableListOf<PickedPhotos>()
        val unregister = inbox.register(ME) { mine += it }
        val unregisterOther = inbox.register("other") { theirs += it }
        val first = picks(1)
        inbox.deliver(ME, first)
        unregisterOther()
        val second = picks(1)
        inbox.deliver(ME, second)
        assertEquals(listOf(first, second), mine)
        // Held for me, whoever comes first.
        unregister()
        val third = picks(1)
        inbox.deliver(ME, third)
        inbox.register("other") { theirs += it }
        assertEquals(emptyList(), theirs)
        inbox.register(ME) { mine += it }
        assertEquals(listOf(first, second, third), mine)
    }

    /** Two screens at once, as when a reminder opens a check-in over the picker; one is recreated meanwhile. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun eachScreenGetsWhatItAskedFor() = runComposeUiTest {
        val inbox = PickedPhotoInbox()
        val asked = mutableListOf<String>()
        val picker = PhotoPicker(launch = { asked += it }, launchOne = { asked += it }, results = inbox)
        val got = mutableMapOf<String, PickedPhotos>()
        val screens = mutableMapOf<String, PhotoPicks?>()
        var shown by mutableStateOf(listOf("person"))
        setContent {
            val saved = rememberSaveableStateHolder()
            CompositionLocalProvider(LocalPhotoPicker provides picker) {
                for (name in shown) saved.SaveableStateProvider(name) { screens[name] = rememberPhotoPicks { got[name] = it } }
            }
        }
        runOnIdle { screens.getValue("person")!!.pickOne() }
        shown = listOf("check-in")
        waitForIdle()
        val picked = picks(1)
        inbox.deliver(asked.single(), picked)
        assertEquals(emptyMap(), got)
        shown = listOf("person")
        waitForIdle()
        assertEquals(mapOf("person" to picked), got)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun withoutAPickerThereIsNothingToAsk() = runComposeUiTest {
        var picks: PhotoPicks? = PhotoPicks({}, {})
        setContent { picks = rememberPhotoPicks {} }
        runOnIdle { assertNull(picks) }
    }
}
