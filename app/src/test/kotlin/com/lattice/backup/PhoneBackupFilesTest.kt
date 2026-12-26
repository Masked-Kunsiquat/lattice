package com.lattice.backup

import com.lattice.core.data.backup.BackupPart
import com.lattice.core.data.backup.BackupTooLargeException
import com.lattice.features.settings.GoogleCopy
import com.lattice.features.settings.PhoneBackupState
import com.lattice.features.settings.PhoneCopy
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertArrayEquals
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

    private var runs = 0

    /** A whole backup of [whole] bytes that lacks [missing] photos, and one without any of [small]. No two are alike inside. */
    private fun make(whole: Int, small: Int = 1, day: LocalDate = today, encrypted: Boolean = true, missing: Int = 0, limit: Long = 100) = runBlocking {
        runs++
        files.make(day, limit, stillEncrypted = { encrypted }) { photos, sink ->
            val size = if (photos) whole else small
            sink.write(ByteArray(size) { (runs * 2 + if (photos) 0 else 1).toByte() }, 0, size)
            if (photos) missing else 0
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
        assertEquals(GoogleCopy.OLDER, state().google) // the same day, and yet not the last
        make(whole = 502, small = 102, day = LocalDate(2026, 12, 26))
        assertEquals(GoogleCopy.OLDER, state().google)
        make(whole = 91)
        assertEquals(GoogleCopy.WHOLE, state().google)
    }

    /** Android came to take less: the earlier one would be refused as well. */
    @Test fun anEarlierOneOverALowerLimitIsNotOfferedEither() {
        make(whole = 90)
        make(whole = 95, small = 11, limit = 10)
        assertEquals(mapOf(FOR_TRANSFER to 95), sizes())
    }

    /** CodeRabbit on #220: only the one for the cloud arrived, and the new whole one can't be put in place. */
    @Test fun aDeclinedOneStaysUntilAWholeOneIsInPlace() {
        make(whole = 60)
        arrive()
        root.resolve(FOR_TRANSFER).deleteRecursively()
        runBlocking { files.decline() }
        val kept = files.arrived().readBytes()
        root.resolve("$FOR_TRANSFER/lattice-backup-encrypted.zip/in the way").mkdirs()
        assertThrows(IOException::class.java) { make(whole = 7) }
        assertArrayEquals(kept, files.arrived().readBytes())
        assertEquals(PhoneBackupState(arrived = PhoneCopy(today, photos = true), asks = false), state())
    }

    /** Stopped between the two renames, the note is about the file before: better no day than a wrong one. */
    @Test fun aNoteAboutAnotherFileIsNotBelieved() {
        val about = root.resolve("$FOR_CLOUD/about.txt")
        // From one without photos to a whole one, back again, and between two of the same size.
        for ((before, after, google) in listOf(
            Triple(101 to 50, 60 to 1, GoogleCopy.WHOLE),
            Triple(60 to 1, 101 to 50, GoogleCopy.NO_PHOTOS),
            Triple(60 to 1, 101 to 60, GoogleCopy.NO_PHOTOS),
        )) {
            make(before.first, before.second)
            val old = about.readText()
            make(after.first, after.second)
            about.writeText(old)
            assertEquals("$before to $after", google, state().google)
        }
        arrive()
        root.resolve(FOR_TRANSFER).deleteRecursively()
        assertEquals(PhoneCopy(null, photos = true), state().arrived)
    }

    /** One too large to restore is refused by the export itself. The writing in it still gets away. */
    @Test fun withoutAWholeOneTheOtherIsStillMade() {
        runBlocking {
            files.make(today, 100, { true }) { photos, sink ->
                sink.write(ByteArray(40), 0, 40)
                if (photos) throw BackupTooLargeException(BackupPart.ZIP)
                0
            }
        }
        assertEquals(mapOf(FOR_CLOUD to 40), sizes())
        assertEquals(PhoneBackupState(made = PhoneCopy(today, photos = false), google = GoogleCopy.NO_PHOTOS), state())
    }

    /** The photos' key failed or is gone: what is here may be the last to have them, and must not go the same night. */
    @Test fun oneThatLacksPhotosDoesNotReplaceABetterOneForAWeek() {
        make(whole = 60)
        make(whole = 20, missing = 3, day = LocalDate(2026, 12, 26))
        assertEquals(mapOf(FOR_TRANSFER to 60, FOR_CLOUD to 60), sizes())
        assertEquals(PhoneCopy(today, photos = true) to 3, state().let { it.made to it.photosLeftOut })
        // It passed.
        make(whole = 61, day = LocalDate(2026, 12, 27))
        assertEquals(61 to 0, sizes()[FOR_TRANSFER] to state().photosLeftOut)
        // It did not: after a week the writing counts for more, and from then on it is no worse than the last.
        make(whole = 20, missing = 3, day = LocalDate(2027, 1, 2))
        assertEquals(61, sizes()[FOR_TRANSFER])
        make(whole = 21, missing = 3, day = LocalDate(2027, 1, 3))
        make(whole = 22, missing = 3, day = LocalDate(2027, 1, 4))
        assertEquals(mapOf(FOR_TRANSFER to 22, FOR_CLOUD to 22), sizes())
        // A large journal: Google's copy never had them, so it goes on as usual.
        make(whole = 200, small = 5, day = LocalDate(2027, 1, 5))
        make(whole = 150, small = 6, missing = 9, day = LocalDate(2027, 1, 6))
        assertEquals(mapOf(FOR_TRANSFER to 200, FOR_CLOUD to 6), sizes())
    }

    /** Declined, it goes with the first new one: its owner was told so, and it is not this journal. */
    @Test fun aDeclinedOneIsNotKeptForItsPhotos() {
        make(whole = 60)
        arrive()
        runBlocking { files.decline() }
        make(whole = 20, missing = 3)
        assertEquals(mapOf(FOR_TRANSFER to 20, FOR_CLOUD to 20), sizes())
        assertEquals(null, state().arrived)
    }

    /** Also when the note beside the one for Google is about the file before it. */
    @Test fun anOlderOneIsSaidToBeEvenIfItsNoteWasLost() {
        make(whole = 60)
        val old = root.resolve("$FOR_CLOUD/about.txt").readText()
        make(whole = 61)
        root.resolve("$FOR_CLOUD/about.txt").writeText(old)
        make(whole = 500, small = 200)
        assertEquals(GoogleCopy.OLDER, state().google)
        make(whole = 501, small = 201)
        assertEquals(GoogleCopy.OLDER, state().google)
    }

    /** A run that was killed just as encryption was turned off may have left a readable half behind. */
    @Test fun noDraftIsLeftOnceEncryptionIsOff() {
        private.resolve("phone-backup-drafts").mkdirs()
        private.resolve("phone-backup-drafts/whole").writeText("readable")
        runBlocking { files.remove() }
        assertFalse(private.resolve("phone-backup-drafts").exists())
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
        assertEquals(listOf("phone-backup.left-out", "phone-backup.note"), private.list()!!.sorted())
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
                0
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
        // A refusal doesn't say what for. A transfer allows far more than the cloud.
        assertTrue(isCloudLimit(2L * 1024 * 1024))
        assertFalse(isCloudLimit(2L * 1024 * 1024 * 1024) || isCloudLimit(0))
    }
}
