package com.lattice.core.data

import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.daylio.AssetKind
import com.lattice.core.data.daylio.DaylioFormatException
import com.lattice.core.data.daylio.DaylioProblem
import com.lattice.core.data.daylio.JavaZipWalker
import com.lattice.core.data.daylio.OpenFile
import com.lattice.core.data.daylio.readDaylio
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking

/**
 * Android's zip path check (API 34+) refuses entry names starting with `/` by default; Daylio's
 * photo members do. Run on an API 34+ device: `./gradlew :core:data:connectedAndroidDeviceTest`.
 * Invented data only.
 */
class DaylioZipDeviceTest {
    private val checksum = "a".repeat(32)
    private val json = """
        {"dayEntries":[{"id":1,"datetime":1650000000000,"timeZoneOffset":0,"year":2022,"month":3,"day":15,"hour":5,"minute":20,"mood":1,"tags":[],"assets":[1]}],
         "customMoods":[{"id":1,"mood_group_id":1}],"tags":[],"tag_groups":[],
         "assets":[{"id":1,"checksum":"$checksum","type":1}]}
    """.trimIndent()

    private fun zipWith(photoPath: String): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("backup.daylio"))
            z.write(json.encodeToByteArray())
            z.closeEntry()
            z.putNextEntry(ZipEntry(photoPath))
            z.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0))
            z.closeEntry()
        }
    }.toByteArray()

    private fun open(bytes: ByteArray): OpenFile = { block ->
        var pos = 0
        block(
            BackupSource { buffer ->
                if (pos >= bytes.size) {
                    -1
                } else {
                    minOf(buffer.size, bytes.size - pos).also { n ->
                        bytes.copyInto(buffer, 0, pos, pos + n)
                        pos += n
                    }
                }
            },
        )
    }

    @Test
    fun leadingSlashMembersAreRead() = runBlocking {
        val backup = readDaylio(open(zipWith("/assets/photos/2022/4/$checksum")), JavaZipWalker())
        assertEquals(AssetKind.IMAGE, backup.assets.getValue(1).kind)
    }

    @Test
    fun dotDotMembersAreStillRefused() = runBlocking {
        // Below API 34 there is no platform check; only the relaxed callback is under test here.
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 34)
        val e = assertFailsWith<DaylioFormatException> { readDaylio(open(zipWith("assets/../$checksum")), JavaZipWalker()) }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }
}
