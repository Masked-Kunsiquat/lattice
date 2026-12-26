package com.lattice.features.settings.encryption

import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupProblem
import com.lattice.core.data.backup.EncryptionState
import com.lattice.features.settings.FakeAutoBackupSettings
import com.lattice.features.settings.FakePhoneBackup
import com.lattice.features.settings.english
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

class EncryptionViewModelTest {
    private val password = "correct horse battery"
    private val backups = FakeAutoBackupSettings()
    private val phone = FakePhoneBackup()
    private var photosFreed = 0

    @BeforeTest fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private fun page(purpose: EncryptionPurpose, encryption: FakeBackupEncryption) = EncryptionViewModel(purpose, encryption, backups, phone) { photosFreed++ }

    private fun folder() = runBlocking { backups.setFolder("content://tree/backups") }

    private fun EncryptionViewModel.choose(new: String, again: String = new) {
        onPassword(new)
        onAgain(again)
        goOn()
    }

    private fun EncryptionViewModel.keepCode() {
        onTypedBack(state.value.code.takeLast(4))
        goOn()
    }

    @Test fun settingUpLocksWithWhatWasTypedAndShown() {
        folder()
        val encryption = FakeBackupEncryption()
        val vm = page(EncryptionPurpose.SET_UP, encryption)
        vm.choose(password)
        val shown = vm.state.value.code
        assertEquals(EncryptionState.Off, encryption.state.value) // not before the code was kept
        vm.keepCode()
        assertEquals(password to shown, encryption.password to encryption.code)
        assertEquals(EncryptionResult.TURNED_ON, vm.state.value.result)
        assertEquals(1, backups.backUpNowCalls)
        assertEquals(listOf("make"), phone.calls) // what Android carries must open with these too
        assertEquals(1, photosFreed)
    }

    @Test fun withoutAFolderItSaysSo() {
        val vm = page(EncryptionPurpose.SET_UP, FakeBackupEncryption())
        vm.choose(password)
        vm.keepCode()
        assertEquals(EncryptionResult.TURNED_ON_NO_FOLDER, vm.state.value.result)
        assertEquals(0, backups.backUpNowCalls)
    }

    /** The folder is there: "choose a folder" would be wrong (CodeRabbit on #218). */
    @Test fun aBackupThatCantBeAskedForIsNotAMissingFolder() {
        folder()
        backups.failBackUpNow = IllegalStateException("no")
        val vm = page(EncryptionPurpose.SET_UP, FakeBackupEncryption())
        vm.choose(password)
        vm.keepCode()
        assertEquals(EncryptionResult.TURNED_ON_BACKUP_LATER, vm.state.value.result)
    }

    @Test fun aShortOrMistypedPasswordGoesNowhere() {
        val vm = page(EncryptionPurpose.SET_UP, FakeBackupEncryption())
        for ((new, again) in listOf("eleven char" to "eleven char", password to password.dropLast(1), " ".repeat(20) to " ".repeat(20), "" to "")) {
            vm.choose(new, again)
            assertEquals(EncryptionStep.PASSWORD, vm.state.value.step, "\"$new\" and \"$again\"")
        }
        vm.onPassword("eleven char")
        assertEquals(1, vm.state.value.missing)
        vm.choose("exactly 12 c")
        assertEquals(EncryptionStep.CODE, vm.state.value.step)
    }

    @Test fun theCodeMustBeTypedBack() {
        val encryption = FakeBackupEncryption()
        val vm = page(EncryptionPurpose.SET_UP, encryption)
        vm.choose(password)
        for (typed in listOf("", "P40", "7K3M")) {
            vm.onTypedBack(typed)
            vm.goOn()
            assertEquals(EncryptionState.Off, encryption.state.value, typed)
            assertEquals(typed == "7K3M", vm.state.value.typedBackWrong, typed)
        }
        // As forgiving as the code is: P401 typed with a letter O and an L.
        vm.onTypedBack("p4ol")
        vm.goOn()
        assertIs<EncryptionState.On>(encryption.state.value)
    }

    /** Someone who saved the code and then went back must not have saved a dead one. */
    @Test fun goingBackToThePasswordKeepsTheCode() {
        val encryption = FakeBackupEncryption()
        val vm = page(EncryptionPurpose.SET_UP, encryption)
        vm.choose(password)
        val shown = vm.state.value.code
        assertTrue(vm.back())
        assertEquals(EncryptionStep.PASSWORD, vm.state.value.step)
        vm.choose("a better password")
        assertEquals(shown, vm.state.value.code)
        assertEquals(1, encryption.codesMade)
        assertTrue(vm.back())
        assertFalse(vm.back()) // from the first page Back leaves
        assertEquals(EncryptionState.Off, encryption.state.value)
    }

    @Test fun backWaitsWhileItIsLocking() {
        val encryption = FakeBackupEncryption()
        val vm = page(EncryptionPurpose.SET_UP, encryption)
        vm.choose(password)
        val gate = CompletableDeferred<Unit>().also { encryption.gate = it }
        vm.keepCode()
        assertTrue(vm.state.value.busy)
        assertTrue(vm.back())
        assertEquals(EncryptionStep.CODE, vm.state.value.step)
        vm.goOn() // a second tap does nothing
        val typed = vm.state.value.typedBack
        vm.onTypedBack("other")
        assertEquals(typed, vm.state.value.typedBack)
        gate.complete(Unit)
        assertEquals(EncryptionResult.TURNED_ON_NO_FOLDER, vm.state.value.result)
    }

    @Test fun aFailureIsSaidAndNothingIsClaimed() {
        val encryption = FakeBackupEncryption()
        val vm = page(EncryptionPurpose.SET_UP, encryption)
        vm.choose(password)
        encryption.failure = BackupFormatException(BackupProblem.NOT_ENOUGH_MEMORY)
        vm.keepCode()
        assertEquals("Your phone is short of memory for this. Close other apps and try again.", vm.state.value.problem.english())
        encryption.failure = java.io.IOException("disk full")
        vm.goOn()
        assertEquals("That didn't work: disk full. Nothing was changed.", vm.state.value.problem.english())
        assertNull(vm.state.value.result)
        assertEquals(0, backups.backUpNowCalls)
        encryption.failure = null
        vm.goOn()
        assertEquals(EncryptionResult.TURNED_ON_NO_FOLDER, vm.state.value.result)
    }

    @Test fun checkingTakesEitherSecret() {
        val encryption = FakeBackupEncryption(on = true)
        val vm = page(EncryptionPurpose.CHECK, encryption)
        vm.onSecret("not it")
        vm.goOn()
        assertEquals("That's not your password or your recovery code.", vm.state.value.problem.english())
        vm.onSecret("the old passwor")
        assertNull(vm.state.value.problem) // typing again takes the refusal away
        for (secret in listOf("the old password", encryption.code!!)) {
            val each = page(EncryptionPurpose.CHECK, encryption)
            each.onSecret(secret)
            each.goOn()
            assertEquals(EncryptionResult.CHECKED, each.state.value.result)
        }
        assertEquals(0, backups.backUpNowCalls)
    }

    @Test fun thePasswordChangesOnlyAfterTheOldOne() {
        folder()
        val encryption = FakeBackupEncryption(on = true)
        val vm = page(EncryptionPurpose.CHANGE_PASSWORD, encryption)
        vm.onSecret("not it")
        vm.goOn()
        assertEquals(EncryptionStep.SECRET, vm.state.value.step)
        vm.onSecret(encryption.code!!)
        vm.goOn()
        vm.choose(password)
        assertEquals(password, encryption.password)
        assertEquals("0000-0000-0000-0000-0000-0001", encryption.code)
        assertEquals(EncryptionResult.PASSWORD_CHANGED, vm.state.value.result)
        assertEquals(1, backups.backUpNowCalls)
    }

    @Test fun aNewCodeKeepsThePassword() {
        folder()
        val encryption = FakeBackupEncryption(on = true)
        val vm = page(EncryptionPurpose.NEW_CODE, encryption)
        vm.onSecret(encryption.code!!)
        vm.goOn()
        assertEquals("That's your recovery code. Type your password here.", vm.state.value.problem.english())
        vm.onSecret("the old password")
        vm.goOn()
        val shown = vm.state.value.code
        assertFalse(vm.back()) // Back leaves: the old code still counts
        vm.keepCode()
        assertEquals("the old password" to shown, encryption.password to encryption.code)
        assertEquals(EncryptionResult.NEW_CODE, vm.state.value.result)
        assertEquals(1, backups.backUpNowCalls)
    }

    @Test fun nothingTypedIsKeptOrPrinted() {
        val vm = page(EncryptionPurpose.SET_UP, FakeBackupEncryption())
        vm.choose(password)
        val code = vm.state.value.code
        for (secret in listOf(password, code)) assertFalse(secret in vm.state.value.toString())
        vm.keepCode()
        with(vm.state.value) { assertEquals(listOf("", "", "", "", ""), listOf(secret, password, again, this.code, typedBack)) }
    }
}
