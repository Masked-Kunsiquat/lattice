package com.lattice.core.data

import android.content.Context
import android.graphics.Bitmap
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.core.app.ApplicationProvider
import com.lattice.core.data.backup.BackupCodec
import com.lattice.core.data.backup.BackupDocument
import com.lattice.core.data.backup.BackupRows
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.EntryRow
import com.lattice.core.data.backup.PhotoRow
import com.lattice.core.data.backup.PreparedImport
import com.lattice.core.data.backup.ZipBackupTransfer
import com.lattice.core.data.backup.lock.BackupLocks
import com.lattice.core.data.backup.lock.ExportLocks
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.WrappedKeyFile
import com.lattice.core.data.photos.BitmapPhotoProcessor
import com.lattice.core.data.photos.PhotoCipher
import com.lattice.core.data.photos.PhotoFiles
import com.lattice.core.data.photos.PhotoKeyLostException
import com.lattice.core.data.photos.PhotoKeyStore
import com.lattice.core.data.photos.PhotoSwap
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.security.KeyStoreException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.KeyGenerator
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Uses a test-only alias and file; the app's real `photo.key`, `db.key` and `lattice.db` are untouched. */
class PhotoKeyStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alias = "lattice_photo_wrap_test"
    private val file get() = File(context.noBackupFilesDir, "photo-test.key")

    private fun store() = PhotoKeyStore(context, file, alias)

    /** When true, the final rename onto photo-test.key fails (a crash, or a refused rename). */
    private var failFinalRename = false
    private fun failingStore() = PhotoKeyStore(context, file, alias) { from, to ->
        if (failFinalRename && to == file) false else from.renameTo(to)
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /** Test files only: `photo-test.key`, its `.tmp` and every `photo-test.key.lost-*` archive. */
    private fun resetAll() {
        // Test files only: photo-test.key and every sibling it leaves (.tmp, .tmp.stale-*, .lost-*).
        context.noBackupFilesDir.listFiles().orEmpty()
            .filter { it.name.startsWith("photo-test.key") }
            .forEach { it.delete() }
        keyStore().deleteEntry(alias)
    }

    private fun lostFiles() = context.noBackupFilesDir.list().orEmpty().filter { it.startsWith("photo-test.key.lost-") }

    @Before fun clean() = resetAll()

    @After fun tearDown() = resetAll()

    @Test
    fun keyIsStableAcrossInstances() {
        val first = store().bytes()
        assertEquals(32, first.size)
        assertContentEquals(first, store().bytes())
    }

    @Test
    fun bytesReturnsACopy() {
        val s = store()
        s.bytes().fill(0)
        assertTrue(s.bytes().any { it != 0.toByte() })
    }

    @Test
    fun aCorruptKeyFileIsLostNotReplaced() {
        val corrupt = byteArrayOf(1, 2, 3, 4, 5)
        file.writeBytes(corrupt)
        assertFailsWith<PhotoKeyLostException> { store().bytes() }
        assertContentEquals(corrupt, file.readBytes())
        assertNull(PhotoCipher(store()).decrypt(ByteArray(64), "x.img"))
    }

    @Test
    fun replaceUnusableMakesANewKeyWhenTheKeystoreAliasIsGone() {
        val old = store().bytes()
        val oldFile = file.readBytes()
        keyStore().deleteEntry(alias)
        assertFailsWith<PhotoKeyLostException> { store().bytes() }
        // A new process: no key held in memory, so the lost key is replaced.
        val s = store()
        s.replaceUnusable(77L)
        val fresh = store().bytes()
        assertNotNull(fresh)
        assertEquals(32, fresh.size)
        assertTrue(!old.contentEquals(fresh))
        assertContentEquals(fresh, s.bytes())
        assertContentEquals(oldFile, File(file.parentFile, "photo-test.key.lost-77").readBytes())
    }

    @Test
    fun replaceUnusableMakesAKeyWhenTheFileIsMissing() {
        store().replaceUnusable(77L)
        assertTrue(file.exists())
        assertEquals(32, store().bytes().size)
        assertTrue(lostFiles().isEmpty())
    }

    @Test
    fun aKeyThatFailsToUnlockIsNeverReplaced() {
        // The alias exists, but the file does not unwrap (the same path as a transient Keystore
        // failure): an error, with nothing renamed, deleted or created.
        store().bytes()
        val corrupt = byteArrayOf(1, 2, 3, 4, 5)
        file.writeBytes(corrupt)
        assertFailsWith<PhotoKeyLostException> { store().replaceUnusable(77L) }
        assertContentEquals(corrupt, file.readBytes())
        assertTrue(lostFiles().isEmpty())
        assertTrue(keyStore().containsAlias(alias), "the Keystore alias is kept")
    }

    @Test
    fun aCachedKeyIsKeptAndPersistedWhenItsFileGoesAway() {
        val s = store()
        val key = s.bytes()
        val cipher = PhotoCipher(s)
        val blob = cipher.encrypt("photo".encodeToByteArray(), "a.img")
        file.delete()
        s.replaceUnusable(77L)
        assertContentEquals("photo".encodeToByteArray(), cipher.decrypt(blob, "a.img"))
        // Written back: a new process (a new store) reads the same key, so the photos stay readable.
        assertContentEquals(key, store().bytes())
        assertContentEquals("photo".encodeToByteArray(), PhotoCipher(store()).decrypt(blob, "a.img"))
        assertTrue(lostFiles().isEmpty())
    }

    @Test
    fun aCachedKeyIsKeptAndRewrappedWhenItsAliasGoesAway() {
        val s = store()
        val key = s.bytes()
        val blob = PhotoCipher(s).encrypt("photo".encodeToByteArray(), "a.img")
        val oldFile = file.readBytes()
        keyStore().deleteEntry(alias)
        s.replaceUnusable(77L)
        assertContentEquals(key, store().bytes())
        assertContentEquals("photo".encodeToByteArray(), PhotoCipher(store()).decrypt(blob, "a.img"))
        assertContentEquals(oldFile, File(file.parentFile, "photo-test.key.lost-77").readBytes())
    }

    @Test
    fun aFailedFinalRenameLeavesPhotoKeyAndKeepsACopy() {
        val s = failingStore()
        val key = s.bytes()
        val blob = PhotoCipher(s).encrypt("photo".encodeToByteArray(), "a.img")
        val damaged = byteArrayOf(1, 2, 3, 4, 5)
        file.writeBytes(damaged)
        failFinalRename = true
        assertFailsWith<PhotoKeyLostException> { s.replaceUnusable(77L) }
        assertContentEquals(damaged, file.readBytes(), "photo.key is never moved away")
        assertContentEquals(damaged, File(file.parentFile, "photo-test.key.lost-77").readBytes())
        // The next start finds the complete write-back and uses it: never a fresh key.
        failFinalRename = false
        assertContentEquals(key, store().bytes())
        assertContentEquals("photo".encodeToByteArray(), PhotoCipher(store()).decrypt(blob, "a.img"))
    }

    @Test
    fun aCrashBeforeTheFinalRenameNeverMintsAFreshKey() {
        val s = failingStore()
        val key = s.bytes()
        val blob = PhotoCipher(s).encrypt("photo".encodeToByteArray(), "a.img")
        file.delete()
        failFinalRename = true
        assertFailsWith<PhotoKeyLostException> { s.replaceUnusable(77L) }
        assertTrue(!file.exists())
        failFinalRename = false
        val next = store()
        assertContentEquals(key, next.bytes())
        assertContentEquals("photo".encodeToByteArray(), PhotoCipher(next).decrypt(blob, "a.img"))
    }

    @Test
    fun anImportAfterACrashedWriteBackFinishesItInsteadOfMintingAKey() {
        val s = failingStore()
        val key = s.bytes()
        val blob = PhotoCipher(s).encrypt("photo".encodeToByteArray(), "a.img")
        file.delete()
        failFinalRename = true
        assertFailsWith<PhotoKeyLostException> { s.replaceUnusable(77L) }
        failFinalRename = false
        // A new process whose first photo work is a zip import: replaceUnusable before any bytes().
        val next = store()
        next.replaceUnusable(78L)
        assertContentEquals(key, next.bytes())
        assertContentEquals("photo".encodeToByteArray(), PhotoCipher(next).decrypt(blob, "a.img"))
        assertTrue(context.noBackupFilesDir.list().orEmpty().none { it.startsWith("photo-test.key.tmp.stale") })
    }

    @Test
    fun aWriteNeverSetsAsideATmpThatUnwraps() {
        val key = store().bytes()
        val tmp = File(file.parentFile, "photo-test.key.tmp")
        file.copyTo(tmp)
        val wrapped = WrappedKeyFile(file, alias, recoverTmp = true)
        assertFailsWith<IllegalStateException> { wrapped.create() }
        assertTrue(tmp.exists(), "the complete .tmp is kept")
        assertTrue(context.noBackupFilesDir.list().orEmpty().none { it.startsWith("photo-test.key.tmp.stale") })
        assertContentEquals(key, store().bytes())
    }

    @Test
    fun repeatedWriteBacksKeepOneCopyOfTheSameOldFile() {
        val s = store()
        s.bytes()
        val damaged = byteArrayOf(1, 2, 3, 4, 5)
        file.writeBytes(damaged)
        s.replaceUnusable(77L)
        file.writeBytes(damaged)
        s.replaceUnusable(78L)
        assertEquals(listOf("photo-test.key.lost-77"), lostFiles())
    }

    @Test
    fun replaceUnusableOnAWorkingKeyKeepsIt() {
        val s = store()
        val before = s.bytes()
        val fileBefore = file.readBytes()
        s.replaceUnusable(77L)
        assertContentEquals(before, s.bytes())
        assertContentEquals(before, store().bytes())
        assertContentEquals(fileBefore, file.readBytes())
        assertTrue(!File(file.parentFile, "photo-test.key.lost-77").exists())
    }

    /** Puts an encrypt-only AES key under [alias]: decrypting fails in `cipher.init`, a non-broken failure. */
    private fun encryptOnlyAlias() {
        keyStore().deleteEntry(alias)
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    @Test
    fun aNonBrokenFailureNeverWritesTheCachedKeyBack() {
        val s = store()
        s.bytes()
        val fileBefore = file.readBytes()
        encryptOnlyAlias()
        assertFailsWith<PhotoKeyLostException> { s.replaceUnusable(77L) }
        assertContentEquals(fileBefore, file.readBytes())
        assertTrue(lostFiles().isEmpty())
        assertTrue(!File(file.parentFile, "photo-test.key.tmp").exists())
    }

    @Test
    fun aliasExistsTellsAConfirmedAbsenceFromALookupFailure() {
        store().bytes()
        assertTrue(WrappedKeyFile(file, alias).aliasExists())
        assertFalse(WrappedKeyFile(file, alias, keyLookup = { null }).aliasExists())
        // A failed lookup is never read as "absent" (containsAlias can return false on failure).
        assertFailsWith<KeyStoreException> {
            WrappedKeyFile(file, alias, keyLookup = { throw KeyStoreException("metadata lookup failed") }).aliasExists()
        }
    }

    @Test
    fun aKeystoreLookupFailureNeverReplacesTheKey() {
        val key = store().bytes()
        val fileBefore = file.readBytes()
        val failing = PhotoKeyStore(context, file, alias, keyLookup = { throw KeyStoreException("metadata lookup failed") }) { from, to ->
            from.renameTo(to)
        }
        assertFailsWith<PhotoKeyLostException> { failing.replaceUnusable(77L) }
        assertContentEquals(fileBefore, file.readBytes())
        assertTrue(lostFiles().isEmpty())
        assertContentEquals(key, store().bytes())
    }

    @Test
    fun aTransientFailureWhileMakingANewKeyIsRetried() {
        var failures = 1
        val lookup: (String) -> java.security.Key? = { a ->
            if (failures-- > 0) throw KeyStoreException("busy")
            keyStore().getKey(a, null)
        }
        val flaky = PhotoKeyStore(context, file, alias, keyLookup = lookup) { from, to -> from.renameTo(to) }
        flaky.replaceUnusable(77L) // no photo.key yet: a key is made on the second attempt
        assertTrue(file.exists())
        assertContentEquals(flaky.bytes(), store().bytes())
    }

    // --- the real transfer: an import that stops before commit leaves the key alone ---

    private class Rows : BackupRows {
        var doc = document(emptyList())
        override suspend fun snapshot() = doc
        override suspend fun replaceAll(doc: BackupDocument): DataResult<Unit> = error("not committed here")
        override suspend fun photoFileNames() = doc.photos.map { it.fileName }.toSet()
    }

    private fun jpeg(): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF3366CC.toInt())
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, bytes) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(bytes)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun source(bytes: ByteArray): BackupSource {
        val input = ByteArrayInputStream(bytes)
        return BackupSource { buffer -> input.read(buffer) }
    }

    @Test
    fun aRefusedAndADiscardedZipImportLeaveThePhotoKeyAlone() = runBlocking {
        val root = File(context.cacheDir, "photo-key-import-test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val clock = FixedAppClock(Instant.parse("2026-12-09T12:00:00Z"))
            val keys = store()
            val cipher = PhotoCipher(keys)
            val files = PhotoFiles(root, clock)
            val rows = Rows()
            val transfer = ZipBackupTransfer(
                rows = rows,
                files = files,
                cipher = cipher,
                processor = BitmapPhotoProcessor(),
                renewKeyIfUnusable = { keys.replaceUnusable(clock.now().toEpochMilliseconds()) },
                swap = PhotoSwap(root, clock) { rows.photoFileNames() },
                clock = clock,
                awaitReady = {},
                locks = object : ExportLocks {
                    override suspend fun current() = null

                    override suspend fun adopt(locks: BackupLocks): suspend () -> Unit = {}
                },
            )
            // A stored photo, encrypted with the key as the app does.
            val name = "00000000-0000-0000-0000-0000000000aa"
            val plain = jpeg()
            files.write(files.dir, name, PhotoVariant.FULL, cipher.encrypt(plain, files.fileName(name, PhotoVariant.FULL)))
            rows.doc = document(listOf(photoRow(name)))
            val keyFile = file.readBytes()

            // A zip whose image does not decode is refused.
            val incoming = "00000000-0000-0000-0000-0000000000bb"
            val doc = BackupCodec.encode(document(listOf(photoRow(incoming))))
            val refused = transfer.prepareImport(source(zip("photos/$incoming.jpg" to byteArrayOf(1, 2, 3), "backup.json" to doc)))
            assertIs<DataResult.Error>(refused)

            // A good zip is staged, then discarded.
            val prepared = assertIs<DataResult.Success<PreparedImport>>(
                transfer.prepareImport(source(zip("photos/$incoming.jpg" to jpeg(), "backup.json" to doc))),
            ).data
            transfer.discard(prepared)

            assertContentEquals(keyFile, file.readBytes())
            assertTrue(lostFiles().isEmpty())
            val blob = assertNotNull(files.readBlob(name, PhotoVariant.FULL))
            assertContentEquals(plain, PhotoCipher(store()).decrypt(blob, files.fileName(name, PhotoVariant.FULL)))
        } finally {
            root.deleteRecursively()
        }
    }

    private companion object {
        private fun photoRow(name: String) =
            PhotoRow(id = 1, entryId = 1, fileName = name, position = 0, width = 64, height = 48, addedAt = 5)

        private fun document(photos: List<PhotoRow>) = BackupDocument(
            exportedAt = Instant.fromEpochMilliseconds(1_000),
            entries = listOf(EntryRow(1, EntryKind.ENTRY, 1_000, "2026-12-06", null, null, "x", 1_000, 1_000)),
            trackers = emptyList(),
            trackerEvents = emptyList(),
            people = emptyList(),
            personHandles = emptyList(),
            contacts = emptyList(),
            mentions = emptyList(),
            contexts = emptyList(),
            detailCategories = emptyList(),
            details = emptyList(),
            dates = emptyList(),
            gifts = emptyList(),
            relationshipLabels = emptyList(),
            personLabels = emptyList(),
            personLinks = emptyList(),
            stayInTouch = emptyList(),
            photos = photos,
            personPhotos = emptyList(),
        )
    }
}
