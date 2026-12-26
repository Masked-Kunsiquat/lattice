package com.lattice.backup

import com.lattice.features.settings.GoogleCopy
import com.lattice.features.settings.PhoneBackupState
import com.lattice.features.settings.PhoneCopy
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The files Android carries to another phone (#195): never lost there, never half, never too large. */
class PhoneBackupFilesTest {
    @get:Rule val phone = TemporaryFolder()

    private val today = LocalDate(2026, 12, 25)
    private val root by lazy { phone.root.resolve("files/phone-backup") }
    private val private by lazy { phone.root.resolve("no_backup") }
    private val files by lazy { PhoneBackupFiles(root, private) }

    @Before fun setUp() {
        private.mkdirs()
    }

    /** A whole backup of [whole] bytes, and one without photos of [small]. */
    private fun make(whole: Int, small: Int = 1, day: LocalDate = today, encrypted: Boolean = true, on: PhoneBackupFiles = files) = runBlocking {
        on.make(day, cloudLimit = 100, stillEncrypted = { encrypted }) { photos, sink ->
            val size = if (photos) whole else small
            sink.write(ByteArray(size), 0, size)
        }
    }

    private fun state(of: PhoneBackupFiles = files) = runBlocking { of.state() }

    private fun sizes() = root.walk().filter { it.name.endsWith(".zip") }.associate { it.parentFile.name to it.length().toInt() }

    /** What a new phone has once Android put the files back: all of [root], and nothing that was private. */
    private fun arrive() {
        private.deleteRecursively()
        private.mkdirs()
    }

    @Test fun aSmallJournalGoesWholeToBoth() {
        assertEquals(PhoneBackupState(), state())
        make(whole = 100)
        assertEquals(mapOf(FOR_TRANSFER to 100, FOR_CLOUD to 100), sizes())
        assertEquals(PhoneBackupState(made = PhoneCopy(today, photos = true), google = GoogleCopy.WHOLE), state())
    }

    @Test fun aLargeOneGoesToTheCloudWithoutPhotos() {
        make(whole = 101, small = 100)
        assertEquals(mapOf(FOR_TRANSFER to 101, FOR_CLOUD to 100), sizes())
        assertEquals(PhoneBackupState(made = PhoneCopy(today, photos = true), google = GoogleCopy.NO_PHOTOS), state())
    }

    /** Android refuses a file over its limit, and may then not have the earlier one either. */
    @Test fun oneThatNeverFitsLeavesTheEarlierOneForTheCloud() {
        make(whole = 500, small = 200)
        assertEquals(mapOf(FOR_TRANSFER to 500), sizes())
        assertEquals(GoogleCopy.NONE, state().google)
        make(whole = 90)
        make(whole = 501, small = 101)
        assertEquals(mapOf(FOR_TRANSFER to 501, FOR_CLOUD to 90), sizes())
        assertEquals(GoogleCopy.WHOLE, state().google) // both are today's
        make(whole = 501, small = 101, day = LocalDate(2026, 12, 26))
        assertEquals(GoogleCopy.OLDER, state().google)
    }

    /** Android came to take less: the earlier one would be refused as well. */
    @Test fun anEarlierOneOverALowerLimitIsNotOfferedEither() {
        make(whole = 90)
        runBlocking { files.make(today, 10, { true }) { photos, sink -> ByteArray(if (photos) 95 else 11).let { sink.write(it, 0, it.size) } } }
        assertEquals(mapOf(FOR_TRANSFER to 95), sizes())
    }

    /** CodeRabbit on #220: a new one that can't be put in place must not cost the offer of what arrived. */
    @Test fun aDeclinedOneIsOfferedUntilBothHaveTakenItsPlace() {
        make(whole = 60)
        arrive()
        root.resolve(FOR_CLOUD).deleteRecursively()
        runBlocking { files.decline() }
        root.resolve(FOR_CLOUD).writeText("a file where the folder should be")
        assertThrows(IOException::class.java) { make(whole = 7) }
        assertEquals(60, files.arrived().length())
        assertEquals(PhoneBackupState(arrived = PhoneCopy(today, photos = true), asks = false), state())
    }

    /** Stopped between the two renames, the note is about the file before: better no day than a wrong one. */
    @Test fun aNoteAboutAnotherFileIsNotBelieved() {
        make(whole = 101, small = 50)
        val about = root.resolve("$FOR_CLOUD/about.txt")
        val before = about.readText()
        make(whole = 60)
        about.writeText(before)
        assertEquals(GoogleCopy.WHOLE, state().google)
        arrive()
        root.resolve(FOR_TRANSFER).deleteRecursively()
        assertEquals(PhoneCopy(null, photos = true), state().arrived)
    }

    /** The point of it all: on the new phone, nothing may replace or delete it before its owner has seen it. */
    @Test fun whatArrivesIsKeptUntilItIsAnswered() {
        make(whole = 101, small = 50)
        arrive()
        val waiting = PhoneBackupState(arrived = PhoneCopy(today, photos = true), asks = true)
        assertEquals(waiting, state())
        make(whole = 7, day = LocalDate(2026, 12, 26))
        runBlocking { files.remove() } // encryption is off on a new phone
        assertEquals(mapOf(FOR_TRANSFER to 101, FOR_CLOUD to 50), sizes())
        assertEquals(waiting, state())
        assertEquals(101, files.arrived().length())
    }

    @Test fun fromTheCloudItMayHaveNoPhotos() {
        make(whole = 101, small = 50)
        arrive()
        root.resolve(FOR_TRANSFER).deleteRecursively()
        assertEquals(PhoneCopy(today, photos = false), state().arrived)
        assertEquals(50, files.arrived().length())
    }

    @Test fun declinedItStaysUntilTheFirstNewOne() {
        make(whole = 60)
        arrive()
        runBlocking { files.decline() }
        assertEquals(PhoneBackupState(arrived = PhoneCopy(today, photos = true), asks = false), state())
        runBlocking { files.remove() }
        assertEquals(60, files.arrived().length())
        make(whole = 7)
        assertEquals(mapOf(FOR_TRANSFER to 7, FOR_CLOUD to 7), sizes())
        assertEquals(null, state().arrived)
    }

    @Test fun restoredItIsThisPhones() {
        make(whole = 60)
        arrive()
        runBlocking { files.restored() }
        assertEquals(PhoneBackupState(made = PhoneCopy(today, photos = true), google = GoogleCopy.WHOLE), state())
    }

    /** The journal here was lost, and Lattice starts with an empty one: that must not take the good backup's place. */
    @Test fun afterTheJournalIsLostTheyAreOfferedAndKept() {
        make(whole = 60)
        phoneBackupNote(private).delete()
        make(whole = 3)
        assertEquals(mapOf(FOR_TRANSFER to 60, FOR_CLOUD to 60), sizes())
        assertEquals(PhoneBackupState(arrived = PhoneCopy(today, photos = true), asks = true), state())
    }

    /** Declining when nothing arrived must not make this phone's next files look like another's, nor the other way round. */
    @Test fun decliningNothingChangesNothing() {
        runBlocking { files.decline() }
        make(whole = 5)
        runBlocking { files.decline() }
        assertEquals(PhoneCopy(today, photos = true), state().made)
    }

    @Test fun aFailureKeepsTheLastOneAndLeavesNoHalf() {
        make(whole = 60)
        assertThrows(IOException::class.java) {
            runBlocking {
                files.make(today, 100, { true }) { _, sink ->
                    sink.write(ByteArray(30), 0, 30)
                    throw IOException("disk full")
                }
            }
        }
        assertEquals(mapOf(FOR_TRANSFER to 60, FOR_CLOUD to 60), sizes())
        assertEquals(listOf("phone-backup.note"), private.list()!!.toList())
    }

    @Test fun turningEncryptionOffDeletesThem() {
        make(whole = 60)
        runBlocking { files.remove() }
        assertFalse(root.exists())
        // Turned off while one was being made: it must not come back after that.
        make(whole = 60, encrypted = false)
        assertFalse(root.exists())
        assertEquals(PhoneBackupState(), state())
    }

    /** The day only informs: without it the backup is still there to restore. */
    @Test fun aLostDayLosesNoBackup() {
        make(whole = 60)
        arrive()
        root.walk().filter { it.name == "about.txt" }.toList().forEach(File::delete)
        assertEquals(PhoneBackupState(arrived = PhoneCopy(null, photos = true), asks = true), state())
    }

    /** Android's own backup may run at any time: only finished files may be in its folder. */
    @Test fun nothingUnfinishedIsEverWhereAndroidLooks() {
        make(whole = 60)
        runBlocking {
            files.make(today, 100, { true }) { _, sink ->
                sink.write(ByteArray(30), 0, 30)
                assertEquals(setOf("lattice-backup-encrypted.zip", "about.txt"), root.walk().filter(File::isFile).map { it.name }.toSet())
                assertEquals(mapOf(FOR_TRANSFER to 60, FOR_CLOUD to 60), sizes())
            }
        }
        assertEquals(mapOf(FOR_TRANSFER to 30, FOR_CLOUD to 30), sizes())
    }

    @Test fun theLimitIsAndroidsWhenItIsLower() {
        assertEquals(CLOUD_LIMIT, cloudLimit(null))
        assertEquals(CLOUD_LIMIT, cloudLimit("nonsense"))
        assertEquals(CLOUD_LIMIT, cloudLimit((1L shl 40).toString()))
        assertTrue(cloudLimit("${2L * 1024 * 1024}\n") in 1L..<2L * 1024 * 1024)
        assertEquals(0, cloudLimit("10"))
    }
}
