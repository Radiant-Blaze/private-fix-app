package com.privatefix.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Static shortcut definitions are also checked on-device; this JVM test keeps the
 * route extras verifiable without an emulator.
 */
class ShortcutDefinitionsTest {

    private val shortcuts: org.w3c.dom.Document by lazy {
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(File("src/main/res/xml/shortcuts.xml"))
    }

    @Test
    fun storageShortcutResolvesToStorageCare() {
        val nodes = shortcuts.getElementsByTagName("shortcut")
        val entries = (0 until nodes.length).map { index -> nodes.item(index) }
        val storage = entries.firstOrNull { node ->
            node.attributes.getNamedItem("android:shortcutId")?.nodeValue == "storage_scan"
        }
        assertTrue("storage_scan shortcut is missing", storage != null)
        val extras = (storage as org.w3c.dom.Element).getElementsByTagName("extra")
        val routes = (0 until extras.length).mapNotNull { index ->
            val extra = extras.item(index)
            if (extra.attributes.getNamedItem("android:name")?.nodeValue == "shortcut_destination") {
                extra.attributes.getNamedItem("android:value")?.nodeValue
            } else {
                null
            }
        }
        assertEquals(listOf("storage_care"), routes)
        assertEquals(Destination.StorageCare, Destination.fromRoute(routes.single()))
    }
}
