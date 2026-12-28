package app.receptor.broker

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import receptor.core.modules.ModuleProtocol

class ManifestQueriesTest {
    private fun Element.children(tag: String): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == tag }

    private fun Element.names(tag: String): Set<String> = children(tag).map { it.getAttribute("android:name") }.toSet()

    private fun readManifest(): Element = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement

    @Test fun `the broker can see the home app, so the home screen and Recents are recognised`() {
        val manifest = readManifest()
        val intents = manifest.children("queries").flatMap { it.children("intent") }
        assertTrue(intents.any { "android.intent.action.MAIN" in it.names("action") && "android.intent.category.HOME" in it.names("category") })
    }

    @Test fun `the broker can see the front Shell and every sandbox, so it can tell who is calling`() {
        val packages = readManifest().children("queries").flatMap { it.children("package") }.map { it.getAttribute("android:name") }.toSet()
        assertTrue(packages.containsAll(SandboxSlot.packageNames + Wire.FRONT_SHELL_PACKAGE))
    }

    @Test fun theBrokerDefinesTheModuleBindPermissionAndQueriesForModules() {
        val manifest = readManifest()
        val permissions = manifest.children("permission")
            .filter { it.getAttribute("android:name") == ModuleProtocol.BIND_PERMISSION }
        assertEquals(listOf("signature"), permissions.map { it.getAttribute("android:protectionLevel") })
        val intents = manifest.children("queries").flatMap { it.children("intent") }
        assertTrue(intents.any { ModuleProtocol.DISCOVERY_ACTION in it.names("action") })
    }
}
