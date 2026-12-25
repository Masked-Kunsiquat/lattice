package com.lattice.core.data.backup.lock

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue

/**
 * "Opened without Lattice" is only true if the official age program does it. CI downloads it and sets
 * `AGE_HOME` to its folder; without that these are skipped on a laptop and fail on CI.
 */
class OfficialAgeTest {
    private val home = System.getenv("AGE_HOME")?.let(::File)
    private val work = File.createTempFile("age", "").also {
        it.delete()
        it.mkdirs()
    }

    @AfterTest fun tearDown() {
        work.deleteRecursively()
    }

    private fun needAge() {
        if (System.getenv("CI") == "true") assertTrue(home != null, "CI must set AGE_HOME")
        assumeTrue("AGE_HOME is not set", home != null)
    }

    /** Runs one of age's programs in [work]; its exit code and what it printed. */
    private fun run(program: String, vararg args: String, passphrase: String? = null): Pair<Int, String> {
        val file = listOf(program, "$program.exe").map { File(home, it) }.first { it.exists() }
        val process = ProcessBuilder(file.path, *args).directory(work).redirectErrorStream(true).apply {
            // age finds its passphrase helper on the path.
            environment()["PATH"] = home!!.path + File.pathSeparator + environment()["PATH"]
            passphrase?.let { environment()["AGE_PASSPHRASE"] = it }
        }.start().endingInAMinute()
        val printed = process.inputStream.bufferedReader().readText()
        return process.waitFor() to printed
    }

    /** Ends a program that hangs, so that reading what it prints ends too. */
    private fun Process.endingInAMinute(): Process = also {
        thread(isDaemon = true) { if (!waitFor(60, TimeUnit.SECONDS)) destroyForcibly() }
    }

    private fun writeAndUnzip(inside: ByteArray): File {
        val locks = BackupLock(workFactor = 10).make(PASSWORD, CODE)
        val zip = File(work, "encrypted.zip")
        LockedBackup.write(zip.outputStream(), locks).use { it.write(inside) }
        ZipInputStream(zip.inputStream()).use { z -> generateSequence { z.nextEntry }.forEach { File(work, it.name).writeBytes(z.readBytes()) } }
        return zip
    }

    /** Exactly the command the file's own text gives. age asks on a terminal, so this needs Linux's `script` (CI). */
    @Test fun theCommandInTheFileOpensIt() {
        needAge()
        assumeTrue("needs a terminal", File("/usr/bin/script").exists())
        val inside = Random(6).nextBytes(100_000)
        writeAndUnzip(inside)
        val command = File(work, LockedBackup.MARKER).readLines().map { it.trim() }.single { it.startsWith("age ") }
        for ((lock, secret) in listOf(LockedBackup.PASSWORD to PASSWORD, LockedBackup.RECOVERY_CODE to CODE)) {
            val process = ProcessBuilder("script", "-qec", home!!.path + "/" + command.replace(LockedBackup.PASSWORD, lock), "/dev/null")
                .directory(work).redirectErrorStream(true).start().endingInAMinute()
            val printed = StringBuilder()
            while ("passphrase" !in printed) printed.append(process.inputStream.read().also { assertTrue(it >= 0, printed.toString()) }.toChar())
            process.outputStream.apply { write("$secret\n".toByteArray()) }.flush()
            assertEquals(0, process.waitFor(), printed.toString())
            assertContentEquals(inside, File(work, "backup.zip").readBytes())
            File(work, "backup.zip").delete()
        }
    }

    /** The same in two steps, which needs no terminal. */
    @Test fun ageOpensOursWithThePasswordAndWithTheCode() {
        needAge()
        val inside = Random(5).nextBytes(200_000)
        writeAndUnzip(inside)
        for ((lock, secret) in listOf(LockedBackup.PASSWORD to PASSWORD, LockedBackup.RECOVERY_CODE to CODE)) {
            assertEquals(0 to "", run("age", "-d", "-j", "batchpass", "-o", "key.txt", lock, passphrase = secret))
            assertEquals(0 to "", run("age", "-d", "-i", "key.txt", "-o", "opened.zip", LockedBackup.DATA))
            assertContentEquals(inside, File(work, "opened.zip").readBytes())
            assertNotEquals(0, run("age", "-d", "-j", "batchpass", "-o", "no.txt", lock, passphrase = "$secret!").first)
        }
    }

    /** So that an update of the library cannot quietly go back to the older kind of key. */
    @Test fun ageCallsEveryLockedMemberSafeFromQuantumComputers() {
        needAge()
        writeAndUnzip(ByteArray(100))
        for (member in listOf(LockedBackup.PASSWORD, LockedBackup.RECOVERY_CODE, LockedBackup.DATA)) {
            assertTrue("uses post-quantum encryption" in run("age-inspect", member).second, member)
        }
        assertTrue("mlkem768x25519" in run("age-inspect", LockedBackup.DATA).second)
    }

    /** The other way round, from a file made once with age 1.4.0 and never changed (`resources/age/README.md`). */
    @Test fun weOpenWhatAgeMade() = runBlocking {
        for (secret in listOf(PASSWORD, CODE)) {
            javaClass.getResourceAsStream("/age/made-by-age.zip")!!.buffered().use { file ->
                assertTrue(LockedBackup.isLocked(file))
                val backup = LockedBackup.read(file)
                val key = (BackupLock().open(backup.password, backup.recoveryCode, secret) as Unlocking.Opened).key
                assertEquals("made by the official age", backup.open(key) { it.readBytes().decodeToString() })
            }
        }
    }
}
