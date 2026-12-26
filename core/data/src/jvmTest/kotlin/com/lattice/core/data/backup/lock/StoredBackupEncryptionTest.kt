package com.lattice.core.data.backup.lock

import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.EncryptionUnreadableException
import com.lattice.core.data.backup.SecretCheck
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class StoredBackupEncryptionTest {
    private val folder = Files.createTempDirectory("encryption-test").toFile()
    private val file = File(folder, "backup.locks")
    private val monday = Instant.parse("2026-12-21T10:00:00Z")
    private val friday = Instant.parse("2026-12-25T10:00:00Z")

    /** As after a restart: nothing remembered. */
    private fun stored(now: Instant = monday) = StoredBackupEncryption(file, FixedAppClock(now), quickLock)

    private fun setUp(password: String = PASSWORD, code: String = CODE) = runBlocking { stored().setUp(password, code).value() }

    private fun <T> DataResult<T>.value(): T = assertIs<DataResult.Success<T>>(this).data

    private fun state() = runBlocking { stored().state.first() }

    @AfterTest fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test fun itIsOffUntilSetUp() = runBlocking {
        assertEquals(EncryptionState.Off, state())
        assertNull(stored().current())
    }

    @Test fun setUpSurvivesARestartAndBothSecretsOpenIt() = runBlocking {
        setUp()
        assertEquals(EncryptionState.On(monday, monday), state())
        val locks = assertNotNull(stored().current())
        assertEquals(locks.publicHalf, quickLock.keyFor(locks, PASSWORD).publicHalf)
        assertEquals(locks.publicHalf, quickLock.keyFor(locks, CODE).publicHalf)
    }

    @Test fun aScreenThatIsWatchingSeesEachChange() = runBlocking {
        val encryption = stored()
        assertEquals(EncryptionState.Off, encryption.state.first())
        encryption.setUp(PASSWORD, CODE).value()
        assertIs<EncryptionState.On>(encryption.state.first())
        encryption.turnOff().value()
        assertEquals(EncryptionState.Off, encryption.state.first())
    }

    /** What is on the phone must not open a backup, so it can't hold what does. */
    @Test fun neitherSecretNorTheKeyIsStored() = runBlocking {
        setUp()
        val written = folder.walk().filter { it.isFile }.joinToString("\n") { it.readText() }
        for (secret in listOf(PASSWORD, CODE, "AGE-SECRET-KEY")) assertFalse(secret in written, secret)
    }

    @Test fun checkingNotesTheDayOnlyWhenRight() = runBlocking {
        setUp()
        assertEquals(SecretCheck.WRONG, stored(friday).check("not it at all").value())
        assertEquals(EncryptionState.On(monday, monday), state())
        for (secret in listOf(PASSWORD, CODE)) assertEquals(SecretCheck.RIGHT, stored(friday).check(secret).value())
        assertEquals(EncryptionState.On(since = monday, checkedAt = friday), state())
    }

    @Test fun onlyThePasswordWillDoWhereItIsAskedFor() = runBlocking {
        setUp()
        assertEquals(SecretCheck.PASSWORD_NEEDED, stored(friday).checkPassword(CODE).value())
        assertEquals(EncryptionState.On(monday, monday), state())
        assertEquals(SecretCheck.WRONG, stored().checkPassword("not it at all").value())
        assertEquals(SecretCheck.RIGHT, stored().checkPassword(PASSWORD).value())
    }

    @Test fun aNewPasswordReplacesTheOldAndTheCodeStays() = runBlocking {
        setUp()
        val before = assertNotNull(stored().current())
        assertEquals(SecretCheck.RIGHT, stored(friday).changePassword(CODE, "another long password").value())
        val after = assertNotNull(stored().current())
        assertEquals(before.publicHalf, after.publicHalf)
        assertContentEquals(before.recoveryCode, after.recoveryCode)
        assertEquals(SecretCheck.WRONG, stored().check(PASSWORD).value())
        for (secret in listOf("another long password", CODE)) assertEquals(SecretCheck.RIGHT, stored().check(secret).value())
    }

    @Test fun aWrongPasswordChangesNothing() = runBlocking {
        setUp()
        val before = file.readBytes()
        assertEquals(SecretCheck.WRONG, stored(friday).changePassword("not it at all", "another long password").value())
        assertContentEquals(before, file.readBytes())
    }

    /** A new recovery code: the old one must no longer open what is backed up from now on. */
    @Test fun settingUpAgainStartsWithANewKey() = runBlocking {
        setUp()
        val before = assertNotNull(stored().current())
        val code = stored().newRecoveryCode()
        assertIs<DataResult.Success<Unit>>(stored(friday).setUp(PASSWORD, code))
        assertEquals(EncryptionState.On(since = monday, checkedAt = friday), state())
        assertNotEquals(before.publicHalf, assertNotNull(stored().current()).publicHalf)
        assertEquals(SecretCheck.WRONG, stored().check(CODE).value())
        assertEquals(SecretCheck.RIGHT, stored().check(code).value())
    }

    /** The rule everything rests on: whatever became of the file, backups never quietly go back to being readable. */
    @Test fun aFileThatCantBeReadIsNeverOff() = runBlocking {
        setUp()
        val whole = file.readText()
        val lock = Regex("\"password\":\"([^\"]+)\"").find(whole)!!.groupValues[1]
        val other = if (lock[lock.length / 2] == 'A') 'B' else 'A'
        val broken = mapOf(
            "empty" to "",
            "cut short" to whole.take(whole.length / 2),
            "one letter of a lock" to whole.replace(lock, lock.replaceRange(lock.length / 2, lock.length / 2 + 1, other.toString())),
            "no checksum" to whole.substringAfter('\n'),
            "something else" to "hello",
        )
        for ((what, text) in broken) {
            assertNotEquals(whole, text, what)
            file.writeText(text)
            assertEquals(EncryptionState.Unreadable, state(), what)
            assertFailsWith<EncryptionUnreadableException>(what) { stored().current() }
            assertIs<DataResult.Error>(stored().check(PASSWORD), what)
        }
    }

    @Test fun aFolderInItsPlaceIsNotOffEither() = runBlocking<Unit> {
        file.mkdirs()
        assertEquals(EncryptionState.Unreadable, state())
        assertFailsWith<EncryptionUnreadableException> { stored().current() }
    }

    @Test fun anUnreadableFileCanBeSetUpAgainOrTurnedOff() = runBlocking {
        file.writeText("hello")
        setUp()
        assertIs<EncryptionState.On>(state())
        file.writeText("hello")
        stored().turnOff().value()
        assertEquals(EncryptionState.Off, state())
    }

    /** A write that was cut off leaves its `.tmp`: what was set before still counts. */
    @Test fun aHalfWrittenChangeIsIgnored() = runBlocking {
        setUp()
        File(file.path + ".tmp").writeText("half")
        assertIs<EncryptionState.On>(state())
        assertEquals(SecretCheck.RIGHT, stored().check(PASSWORD).value())
    }

    @Test fun aRestoredBackupsLocksAreTakenOverOnlyWhereThereAreNone() = runBlocking {
        val theirs = quickLock.make("the other phone's password", stored().newRecoveryCode())
        stored(friday).adopt(theirs)
        assertEquals(EncryptionState.On(friday, friday), state())
        assertEquals(theirs.publicHalf, assertNotNull(stored().current()).publicHalf)

        val third = quickLock.make("a third password", stored().newRecoveryCode())
        stored().adopt(third)
        assertEquals(theirs.publicHalf, assertNotNull(stored().current()).publicHalf)
    }

    /** The restore the locks came with failed: the phone is as it was, a broken setting included. */
    @Test fun adoptingCanBeUndone() = runBlocking<Unit> {
        val theirs = quickLock.make("the other phone's password", stored().newRecoveryCode())
        stored().adopt(theirs)()
        assertEquals(EncryptionState.Off, state())
        file.writeText("hello")
        stored().adopt(theirs)()
        assertEquals("hello", file.readText())
        assertEquals(EncryptionState.Unreadable, state())
        setUp()
        val own = file.readText()
        stored().adopt(theirs)()
        assertEquals(own, file.readText())
    }

    /** One passing failure must not stop every backup until the app is restarted (CodeRabbit on #218). */
    @Test fun whatCouldNotBeReadIsTriedAgain() = runBlocking<Unit> {
        setUp()
        val whole = file.readText()
        val encryption = stored()
        file.writeText("hello")
        assertEquals(EncryptionState.Unreadable, encryption.state.first())
        file.writeText(whole)
        assertIs<EncryptionState.On>(encryption.state.first())
        // And found broken by an export, it shows at once.
        file.writeText("hello")
        assertFailsWith<EncryptionUnreadableException> { encryption.current() }
        file.writeText(whole)
        assertIs<EncryptionState.On>(encryption.state.first())
    }

    @Test fun aBreakFoundByAnExportShowsOnThePage() = runBlocking<Unit> {
        setUp()
        val encryption = stored()
        val seen = Channel<EncryptionState>(Channel.UNLIMITED)
        val watching = launch(Dispatchers.IO) { encryption.state.collect { seen.send(it) } }
        withTimeout(10_000) {
            // The page is up before anything breaks: it must be told, not find out by asking again.
            assertIs<EncryptionState.On>(seen.receive())
            file.writeText("hello")
            assertFailsWith<EncryptionUnreadableException> { encryption.current() }
            assertEquals(EncryptionState.Unreadable, seen.receive())
        }
        watching.cancel()
    }

    @Test fun aCodeChosenAsThePasswordIsAPassword() = runBlocking<Unit> {
        setUp(password = CODE)
        assertEquals(SecretCheck.RIGHT, stored().checkPassword(CODE).value())
        // A password counts exactly as typed: what is checked here is locked with next.
        assertEquals(SecretCheck.PASSWORD_NEEDED, stored().checkPassword(CODE.replace("-", "")).value())
    }

    @Test fun nothingButTheFileIsLeftBehind() = runBlocking {
        setUp()
        stored().check(PASSWORD).value()
        assertEquals(listOf("backup.locks"), folder.list().orEmpty().toList())
        stored().turnOff().value()
        assertTrue(folder.list().orEmpty().isEmpty())
    }
}
