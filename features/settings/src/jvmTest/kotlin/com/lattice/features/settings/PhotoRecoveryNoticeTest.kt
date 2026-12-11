package com.lattice.features.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotoRecoveryNoticeTest {
    @Test fun aPendingRecoveryIsShownOnceAndThenDismissed() = runTest {
        var asks = 0
        val notice = PhotoRecoveryNotice { asks++; true }
        assertFalse(notice.visible.value)
        notice.check()
        assertTrue(notice.visible.value)
        assertEquals("Photos not restored yet", PHOTO_RECOVERY_NOTICE_TITLE)
        assertEquals(
            "Some photos from your last import are still being restored. Restart Lattice to try again.",
            PHOTO_RECOVERY_NOTICE_TEXT,
        )
        notice.dismiss()
        assertFalse(notice.visible.value)
        // Once per process start: a new screen (or a recreated activity) asks nothing again.
        notice.check()
        assertFalse(notice.visible.value)
        assertEquals(1, asks)
    }

    @Test fun nothingPendingShowsNothing() = runTest {
        val notice = PhotoRecoveryNotice { false }
        notice.check()
        assertFalse(notice.visible.value)
    }

    @Test fun aFailedAskShowsNothing() = runTest {
        val notice = PhotoRecoveryNotice { error("unreadable") }
        notice.check()
        assertFalse(notice.visible.value)
    }

    @Test fun aCheckCancelledBeforeItAnsweredIsAskedAgain() = runTest {
        val gate = CompletableDeferred<Boolean>()
        var asks = 0
        val notice = PhotoRecoveryNotice { asks++; gate.await() }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { notice.check() }
        first.cancel()
        gate.complete(true)
        notice.check()
        assertTrue(notice.visible.value)
        assertEquals(2, asks)
    }
}
