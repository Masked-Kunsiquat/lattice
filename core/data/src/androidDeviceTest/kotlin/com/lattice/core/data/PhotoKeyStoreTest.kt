package com.lattice.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lattice.core.data.photos.PhotoCipher
import com.lattice.core.data.photos.PhotoKeyLostException
import com.lattice.core.data.photos.PhotoKeyStore
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.KeyStore
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Uses a test-only alias and file; the app's real `photo.key`, `db.key` and `lattice.db` are untouched. */
class PhotoKeyStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alias = "lattice_photo_wrap_test"
    private val file get() = File(context.noBackupFilesDir, "photo-test.key")

    private fun store() = PhotoKeyStore(context, file, alias)

    private fun resetAll() {
        file.delete()
        File(context.noBackupFilesDir, "photo-test.key.tmp").delete()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
    }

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
    fun replaceUnusableMakesANewKey() {
        val s = store()
        val old = s.bytes()
        file.writeBytes(byteArrayOf(9, 9, 9))
        assertFailsWith<PhotoKeyLostException> { store().bytes() }
        s.replaceUnusable(77L)
        val fresh = store().bytes()
        assertNotNull(fresh)
        assertEquals(32, fresh.size)
        assertTrue(!old.contentEquals(fresh))
        assertContentEquals(fresh, s.bytes())
        assertContentEquals(byteArrayOf(9, 9, 9), File(file.parentFile, "photo-test.key.lost-77").readBytes())
        File(file.parentFile, "photo-test.key.lost-77").delete()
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
}
