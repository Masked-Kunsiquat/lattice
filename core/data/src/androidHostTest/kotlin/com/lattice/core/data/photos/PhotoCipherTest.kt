package com.lattice.core.data.photos

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PhotoCipherTest {
    private val cipher = PhotoCipher { ByteArray(32) { it.toByte() } }
    private val plain = ByteArray(100) { (it * 7).toByte() }

    @Test
    fun roundTrip() {
        val blob = cipher.encrypt(plain, "a.img")
        assertContentEquals(plain, cipher.decrypt(blob, "a.img"))
    }

    @Test
    fun wrongNameFails() {
        val blob = cipher.encrypt(plain, "a.img")
        assertNull(cipher.decrypt(blob, "b.img"))
    }

    @Test
    fun tamperedFails() {
        val blob = cipher.encrypt(plain, "a.img")
        blob[blob.size - 20] = (blob[blob.size - 20].toInt() xor 1).toByte()
        assertNull(cipher.decrypt(blob, "a.img"))
    }

    @Test
    fun layoutIsVersionIvCiphertext() {
        val blob = cipher.encrypt(plain, "a.img")
        assertEquals(1.toByte(), blob[0])
        assertEquals(1 + 12 + plain.size + 16, blob.size)
    }

    @Test
    fun keyFailureAndShortBlobGiveNull() {
        val blob = cipher.encrypt(plain, "a.img")
        assertNull(PhotoCipher { error("key lost") }.decrypt(blob, "a.img"))
        assertNull(cipher.decrypt(ByteArray(5), "a.img"))
    }

    @Test
    fun wrongKeySizeIsRefused() {
        val short = PhotoCipher { ByteArray(24) }
        assertFailsWith<IllegalArgumentException> { short.encrypt(plain, "a.img") }
        assertNull(short.decrypt(cipher.encrypt(plain, "a.img"), "a.img"))
    }
}
