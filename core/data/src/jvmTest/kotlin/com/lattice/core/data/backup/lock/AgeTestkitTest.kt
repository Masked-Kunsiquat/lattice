package com.lattice.core.data.backup.lock

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import kage.Age
import kage.crypto.scrypt.ScryptIdentity
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The test files the age format publishes for every program that reads it (`resources/age/README.md`):
 * most are broken in one way each and must be refused. They check the library, so an update of it that
 * reads something it should not fails here.
 */
class AgeTestkitTest {
    private class Vector(val name: String, val fields: Map<String, List<String>>, val file: ByteArray)

    private val vectors: List<Vector> = ZipInputStream(javaClass.getResourceAsStream("/age/cctv-testkit.zip")!!).use { zip ->
        generateSequence { zip.nextEntry }.map { entry ->
            val bytes = zip.readBytes()
            val split = (0 until bytes.size - 1).first { bytes[it] == '\n'.code.toByte() && bytes[it + 1] == '\n'.code.toByte() }
            val fields = bytes.copyOf(split).decodeToString().lines().map {
                it.substringBefore(": ") to it.substringAfter(": ")
            }.groupBy({ it.first }, { it.second })
            val body = bytes.copyOfRange(split + 2, bytes.size)
            Vector(entry.name, fields, if ("compressed" in fields) InflaterInputStream(ByteArrayInputStream(body)).readBytes() else body)
        }.toList()
    }

    @Test fun everyFileIsReadOrRefusedAsItShouldBe() {
        assertEquals(147, vectors.size)
        val wrong = vectors.mapNotNull { vector ->
            val identities = vector.fields["identity"].orEmpty().map { Age.parseIdentities(it.reader().buffered()).single() } +
                vector.fields["passphrase"].orEmpty().map { ScryptIdentity(it.toByteArray(), BackupLock.MAX_WORK_FACTOR) }
            val out = ByteArrayOutputStream()
            val result = runCatching { Age.decryptStream(identities, ByteArrayInputStream(vector.file), out) }
            val expected = vector.fields.getValue("expect").single()
            val problem = when {
                expected != "success" -> if (result.isSuccess) "was read, expected $expected" else null
                result.isFailure -> "was refused: ${result.exceptionOrNull()}"
                sha256(out.toByteArray()) != vector.fields.getValue("payload").single() -> "gave other contents"
                else -> null
            }
            problem?.let { "${vector.name} $it" }
        }
        assertEquals(emptyList(), wrong)
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
