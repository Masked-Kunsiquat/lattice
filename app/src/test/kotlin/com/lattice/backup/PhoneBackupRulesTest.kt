package com.lattice.backup

import android.content.pm.PackageManager
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/**
 * What Android may copy off the phone (#195): the encrypted backups made for it, nothing else. An
 * include leaves out everything it doesn't name, but a section that is missing or empty takes everything.
 */
class PhoneBackupRulesTest {
    private fun xml(path: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(File("src/main/$path")).documentElement

    private fun Element.children() = (0 until childNodes.length).map(childNodes::item).filterIsInstance<Element>()

    private fun Element.rules() = children().map { rule ->
        rule.tagName to
            (0 until rule.attributes.length).associate { rule.attributes.item(it).run { nodeName to nodeValue } }
    }

    private fun only(part: String) = "include" to mapOf("domain" to "file", "path" to "$PHONE_BACKUP/$part/")

    @Test fun onAndroid12AndLater() {
        val rules = xml("res/xml/data_extraction_rules.xml")
        assertEquals("data-extraction-rules", rules.tagName)
        assertEquals(
            mapOf("cloud-backup" to listOf(only(FOR_CLOUD)), "device-transfer" to listOf(only(FOR_CLOUD), only(FOR_TRANSFER))),
            rules.children().associate { it.tagName to it.rules() },
        )
    }

    @Test fun before() {
        val whole = only(FOR_TRANSFER).let { (tag, names) -> tag to names + ("requireFlags" to "deviceToDeviceTransfer") }
        for ((folder, expected) in mapOf("xml" to listOf(only(FOR_CLOUD)), "xml-v28" to listOf(only(FOR_CLOUD), whole))) {
            val rules = xml("res/$folder/backup_rules.xml")
            assertEquals("full-backup-content", rules.tagName)
            assertEquals(folder, expected, rules.rules())
        }
    }

    /**
     * The receiving phone drops what its own rules don't name (AOSP `BackupAgent.isFileEligibleForRestore`),
     * whatever Android the other one had. So whatever a transfer may send, Android 12 and later must name.
     */
    @Test fun whatAnOlderPhoneSendsIsTakenByANewerOne() {
        val taken = xml("res/xml/data_extraction_rules.xml").children().single { it.tagName == "device-transfer" }.rules().map { it.second["path"] }
        for (folder in listOf("xml", "xml-v28")) {
            val sent = xml("res/$folder/backup_rules.xml").rules().map { it.second["path"] }
            assertEquals(folder, emptyList<String>(), sent - taken.toSet())
        }
    }

    /** Android ignores a name it doesn't know, and would then start [com.lattice.LatticeApp] in the middle of a restore. */
    @Test fun latticeStaysOutOfTheWayMeanwhile() {
        val android = "http://schemas.android.com/apk/res/android"
        val app = xml("AndroidManifest.xml").children().single { it.tagName == "application" }
        val properties = app.children().filter { it.tagName == "property" }.associate {
            it.getAttributeNS(android, "name") to
                it.getAttributeNS(android, "value")
        }
        assertEquals(mapOf(PackageManager.PROPERTY_USE_RESTRICTED_BACKUP_MODE to "true"), properties)
    }

    /** No build type or Android version may bring rules of its own, and the manifest must name these. */
    @Test fun theyAreTheOnesInUse() {
        val android = "http://schemas.android.com/apk/res/android"
        val app = xml("AndroidManifest.xml").children().single { it.tagName == "application" }
        val used = listOf("dataExtractionRules", "fullBackupContent", "fullBackupOnly", "backupAgent").map { app.getAttributeNS(android, it) }
        assertEquals(listOf("@xml/data_extraction_rules", "@xml/backup_rules", "true", ".backup.PhoneBackupAgent"), used)
        val files = File("src").walk().filter {
            it.name in setOf("data_extraction_rules.xml", "backup_rules.xml")
        }.map { it.parentFile.invariantSeparatorsPath }
        assertEquals(listOf("src/main/res/xml", "src/main/res/xml", "src/main/res/xml-v28"), files.sorted().toList())
        val others = File("src").walk().filter { it.name == "AndroidManifest.xml" && "main" !in it.invariantSeparatorsPath }
        assertEquals(emptyList<File>(), others.filter { file -> listOf("backup", "extraction").any { it in file.readText().lowercase() } }.toList())
    }
}
