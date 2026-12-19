package io.github.ac50.pintodo

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class BackupRulesTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun parse(path: String): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(File(path))

    private fun children(parent: Element, name: String): List<Element> {
        val all = parent.childNodes
        return (0 until all.length).map { all.item(it) }.filterIsInstance<Element>().filter { it.tagName == name }
    }

    @Test
    fun stateAndSyncSettingsStayOutOfBackups() {
        val root = parse("src/main/res/xml/data_extraction_rules.xml").documentElement
        assertEquals("root element", "data-extraction-rules", root.tagName)
        for (section in listOf("cloud-backup", "device-transfer")) {
            val found = children(root, section)
            assertEquals("number of <$section> elements", 1, found.size)
            val excluded = children(found[0], "exclude").map { it.getAttribute("domain") to it.getAttribute("path") }.toSet()
            assertEquals("<$section> excludes", setOf("file" to "state.json", "sharedpref" to "sync.xml"), excluded)
            assertEquals("<$section> must have no <include> (it would back up only the listed files)", 0, children(found[0], "include").size)
        }
    }

    @Test
    fun manifestUsesTheRulesAndTheNetworkPermissions() {
        val manifest = parse("src/main/AndroidManifest.xml").documentElement
        val application = children(manifest, "application").single()
        assertEquals("android:dataExtractionRules of <application>", "@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
        assertFalse("<application> must not set allowBackup=false (5.10 excludes only two files)", application.getAttributeNS(android, "allowBackup") == "false")
        val permissions = children(manifest, "uses-permission").map { it.getAttributeNS(android, "name") }
        assertTrue("INTERNET missing from <uses-permission>: $permissions", "android.permission.INTERNET" in permissions)
        assertTrue("ACCESS_NETWORK_STATE missing from <uses-permission>: $permissions", "android.permission.ACCESS_NETWORK_STATE" in permissions)
    }
}
