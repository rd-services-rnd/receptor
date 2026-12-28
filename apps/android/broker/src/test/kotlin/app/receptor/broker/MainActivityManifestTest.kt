package app.receptor.broker

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

class MainActivityManifestTest {
    private fun Element.children(tag: String): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == tag }

    @Test fun `main activity uses singleTask launchMode so browser links return to the existing task`() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement
        val main = manifest.children("application").flatMap { it.children("activity") }
            .single { it.getAttribute("android:name") == ".MainActivity" }
        assertEquals("singleTask", main.getAttribute("android:launchMode"))
    }
}
