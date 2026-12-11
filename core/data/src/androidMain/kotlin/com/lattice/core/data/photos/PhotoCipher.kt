package com.lattice.core.data.photos

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The 32-byte photo key. May throw when the key is lost; [PhotoCipher.decrypt] then returns null.
 * [bytes] must return a fresh copy on every call: the cipher zeroes the array after use.
 */
fun interface PhotoKey {
    fun bytes(): ByteArray
}

/**
 * AES-256-GCM over a whole file. Layout: `[1 byte version = 1][12-byte IV][ciphertext + 128-bit tag]`.
 * The file's own name is the AAD, so a blob moved to another name fails to decrypt.
 */
class PhotoCipher(private val key: PhotoKey) {
    private val random = SecureRandom()

    fun encrypt(plain: ByteArray, name: String): ByteArray {
        val iv = ByteArray(IV_SIZE).also { random.nextBytes(it) }
        val keyBytes = key.bytes()
        try {
            require(keyBytes.size == KEY_SIZE) { "The photo key must be 32 bytes" }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(name.toByteArray(Charsets.UTF_8))
            return byteArrayOf(VERSION) + iv + cipher.doFinal(plain)
        } finally {
            keyBytes.fill(0)
        }
    }

    /** The plain bytes, or null on any failure (wrong name, tampering, short blob, lost key). */
    fun decrypt(blob: ByteArray, name: String): ByteArray? =
        try {
            if (blob.size < 1 + IV_SIZE + TAG_BITS / 8 || blob[0] != VERSION) {
                null
            } else {
                val keyBytes = key.bytes()
                try {
                    if (keyBytes.size != KEY_SIZE) {
                        null
                    } else {
                        val cipher = Cipher.getInstance(TRANSFORMATION)
                        cipher.init(
                            Cipher.DECRYPT_MODE,
                            SecretKeySpec(keyBytes, "AES"),
                            GCMParameterSpec(TAG_BITS, blob, 1, IV_SIZE),
                        )
                        cipher.updateAAD(name.toByteArray(Charsets.UTF_8))
                        cipher.doFinal(blob, 1 + IV_SIZE, blob.size - 1 - IV_SIZE)
                    }
                } finally {
                    keyBytes.fill(0)
                }
            }
        } catch (e: Exception) {
            null
        }

    private companion object {
        const val VERSION: Byte = 1
        const val KEY_SIZE = 32
        const val IV_SIZE = 12
        const val TAG_BITS = 128
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
