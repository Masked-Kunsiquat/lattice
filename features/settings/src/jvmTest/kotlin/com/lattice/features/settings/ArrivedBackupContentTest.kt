package com.lattice.features.settings

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** The first page on a phone a backup came along to (#195). */
@OptIn(ExperimentalTestApi::class)
class ArrivedBackupContentTest {
    private val calls = mutableListOf<String>()
    private val waiting = PhoneBackupState(arrived = PhoneCopy(LocalDate(2026, 12, 25), photos = true), asks = true)

    private fun ComposeUiTest.show(phone: FakePhoneBackup) = setContent {
        LatticeTheme { ArrivedBackupScreen(phone, today = LocalDate(2026, 12, 27), onOpen = { calls += "open" }, onDone = { calls += "done" }) }
    }

    @Test fun itSaysWhatCameAndOpensIt() = runComposeUiTest {
        show(FakePhoneBackup(waiting))
        onNodeWithText("There's an encrypted backup from Dec 25 on this phone.", substring = true).assertExists()
        onNodeWithText("It has no photos", substring = true).assertDoesNotExist()
        onNodeWithText("Open my journal").performClick()
        assertEquals(listOf("open"), calls)
    }

    @Test fun startingEmptyAsksFirst() = runComposeUiTest {
        val phone = FakePhoneBackup(waiting)
        show(phone)
        onNodeWithText("Start with an empty journal").performClick()
        onNodeWithTag("confirm-cancel").performClick()
        assertTrue(phone.calls.isEmpty() && calls.isEmpty())
        onNodeWithText("Start with an empty journal").performClick()
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(listOf("decline"), phone.calls)
        assertEquals(listOf("done"), calls)
    }

    /** Else the next start would ask again, or worse, a new backup would take its place unasked. */
    @Test fun anAnswerThatCantBeKeptStaysOnThePage() = runComposeUiTest {
        val phone = FakePhoneBackup(waiting).apply { failure = IllegalStateException("disk full") }
        show(phone)
        onNodeWithText("Start with an empty journal").performClick()
        onNodeWithTag("confirm-delete").performClick()
        onNodeWithText("That couldn't be saved. Try again.").assertExists()
        assertTrue(calls.isEmpty())
    }

    @Test fun oneWithoutPhotosOrADaySaysSo() = runComposeUiTest {
        show(FakePhoneBackup(waiting.copy(arrived = PhoneCopy(day = null, photos = false))))
        onNodeWithText("There's an encrypted backup on this phone.", substring = true).assertExists()
        onNodeWithText("It has no photos", substring = true).assertExists()
    }

    @Test fun withNothingWaitingItLeaves() = runComposeUiTest {
        show(FakePhoneBackup(PhoneBackupState()))
        waitForIdle()
        assertEquals(listOf("done"), calls)
    }
}
