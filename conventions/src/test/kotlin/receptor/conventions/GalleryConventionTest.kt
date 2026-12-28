package receptor.conventions

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

class GalleryConventionTest {
    private val broker = tree.getModuleFolder(ModuleFolder.BROKER.moduleName)

    @Test fun `the debug build adds one private activity and nothing else to the manifest`() {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(broker.resolve("src/debug/AndroidManifest.xml")).documentElement
        val application = root.listChildren().single()
        val activity = application.listChildren().single()
        assertEquals(listOf("application", "activity"), listOf(application.tagName, activity.tagName))
        assertEquals("app.receptor.broker.gallery.GalleryActivity", activity.getAttribute("android:name"))
        assertEquals("false", activity.getAttribute("android:exported"))
        assertEquals(emptyList(), activity.listChildren())
    }

    @Test fun `the gallery lives only in debug and test sources`() {
        val sourceSets = tree.kotlinFiles(ModuleFolder.BROKER.moduleName).filter { "/gallery/" in it.path }
            .map { it.path.substringAfter("/src/").substringBefore('/') }.toSet()
        assertEquals(setOf("androidTest", "debug"), sourceSets)
    }

    private fun Element.listChildren(): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
}
