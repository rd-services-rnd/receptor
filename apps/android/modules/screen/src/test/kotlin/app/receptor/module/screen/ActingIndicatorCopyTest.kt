package app.receptor.module.screen

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

class ActingIndicatorCopyTest {
    @Test fun theIndicatorStatesTheActionAndTheEffectOfStopping() {
        val file = File(checkNotNull(System.getProperty("screen.strings")))
        val entries = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        val strings = (0 until entries.length).map { entries.item(it) as Element }
            .associate { it.getAttribute("name") to it.textContent }
        assertEquals("Demo is using this phone", strings.getValue("pill_named").format("Demo"))
        assertEquals("An agent is using this phone", strings["pill_using_phone"])
        assertEquals("Stop", strings["pill_stop"])
    }
}
