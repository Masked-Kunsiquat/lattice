package com.lattice.features.settings.encryption

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class EncryptionContentTest {
    private val calls = mutableListOf<String>()
    private val actions = EncryptionActions(
        onSecret = {},
        onPassword = {},
        onAgain = {},
        onTypedBack = {},
        onCopy = { calls += "copy $it" },
        onGoOn = { calls += "go on" },
        onBack = { calls += "back" },
    )
    private val settingUp = EncryptionUiState(EncryptionPurpose.SET_UP, EncryptionStep.PASSWORD)
    private val code = "7K3M-9QXT-2VBH-WN5R-C8JD-P4GF"

    private fun ComposeUiTest.show(initial: EncryptionUiState): (EncryptionUiState) -> Unit {
        var state by mutableStateOf(initial)
        setContent { LatticeTheme { EncryptionContent(state, actions) } }
        return { state = it }
    }

    @Test fun thePasswordIsHiddenUntilAskedFor() = runComposeUiTest {
        show(settingUp.copy(password = "correct horse"))
        val dots = "•".repeat("correct horse".length)
        onNodeWithTag("password").assertTextContains(dots)
        onNodeWithContentDescription("Show: Password").performClick()
        onNodeWithTag("password").assertTextContains("correct horse")
        onNodeWithContentDescription("Hide: Password").performClick()
        onNodeWithTag("password").assertTextContains(dots)
    }

    @Test fun thePasswordPageSaysWhatIsMissing() = runComposeUiTest {
        val set = show(settingUp)
        onNodeWithText("At least 12 characters.", substring = true).assertExists()
        onNodeWithText("Nobody can reset this for you").assertExists()
        for ((state, said) in listOf(
            settingUp.copy(password = "eleven char") to "1 more character to go.",
            settingUp.copy(password = "ten chars.") to "2 more characters to go.",
            settingUp.copy(password = "correct horse", again = "correct hoarse") to "These two don't match.",
        )) {
            set(state)
            onNodeWithText(said).assertExists()
            onNodeWithTag("encryption-go-on").assertIsNotEnabled()
        }
        // Right so far is not an error.
        set(settingUp.copy(password = "correct horse", again = "correct"))
        onNodeWithText("These two don't match.").assertDoesNotExist()
        onNodeWithTag("encryption-go-on").assertIsNotEnabled()
        set(settingUp.copy(password = "correct horse", again = "correct horse"))
        onNodeWithText("Good to go.").assertExists()
        onNodeWithTag("encryption-go-on").assertIsEnabled()
    }

    @Test fun theCodeIsShownWholeAndCopiedWhole() = runComposeUiTest {
        val set = show(settingUp.copy(step = EncryptionStep.CODE, code = code))
        onNodeWithTag("recovery-code").assertTextEquals("7K3M-9QXT-2VBH\nWN5R-C8JD-P4GF")
        onNodeWithText("Copy").performScrollTo().performClick()
        onNodeWithText("Copied").assertExists()
        assertEquals(listOf("copy $code"), calls)
        onNodeWithTag("encryption-go-on").assertIsNotEnabled()
        set(settingUp.copy(step = EncryptionStep.CODE, code = code, typedBack = "P4GG"))
        onNodeWithText("That's not it. Look at the end of the code.").assertExists()
        set(settingUp.copy(step = EncryptionStep.CODE, code = code, typedBack = "p4gf"))
        onNodeWithText("Turn on encryption").performClick()
        assertEquals("go on", calls.last())
    }

    /** A box that lost its focus would have to be tapped again to put a typo right. */
    @Test fun aRefusalLeavesTheBoxReadyToType() = runComposeUiTest {
        val checking = EncryptionUiState(EncryptionPurpose.CHECK, EncryptionStep.SECRET, secret = "x")
        val set = show(checking)
        onNodeWithTag("secret").performClick().assertIsFocused()
        set(checking.copy(busy = true))
        waitForIdle()
        set(checking.copy(problem = UiText.Raw("Not it.")))
        onNodeWithTag("secret").assertIsFocused()
    }

    @Test fun nothingCanBeDoneWhileItLocks() = runComposeUiTest {
        show(settingUp.copy(step = EncryptionStep.CODE, code = code, typedBack = "P4GF", busy = true))
        onNodeWithText("Locking, and checking that both open it…").assertExists()
        onNodeWithTag("encryption-go-on").assertIsNotEnabled()
        onNodeWithContentDescription("Back").assertIsNotEnabled()
    }

    @Test fun aRefusedSecretOffersTheWayOut() = runComposeUiTest {
        val checking = EncryptionUiState(EncryptionPurpose.CHECK, EncryptionStep.SECRET, secret = "x")
        val set = show(checking)
        onNodeWithText("Forgot both?", substring = true).assertDoesNotExist()
        set(checking.copy(problem = UiText.Raw("Not it.")))
        onNodeWithText("Not it.").assertExists()
        onNodeWithText("Forgot both?", substring = true).assertExists()
    }
}
