package app.receptor.broker

import org.w3c.dom.Element
import receptor.core.connection.RelayProposal
import receptor.core.gateway.GatewaySignIn
import java.net.URI
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

class ManifestSignInLinkTest {
    private fun Element.children(tag: String): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == tag }

    @Test fun `only the main screen opens the enrolment and server links`() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement
        val activities = manifest.children("application").flatMap { it.children("activity") }
        val opening = activities.flatMap { activity ->
            activity.children("intent-filter").flatMap { it.children("data") }.map { activity.getAttribute("android:name") to (it.getAttribute("android:scheme") to it.getAttribute("android:host")) }
        }
        val relay = URI(RelayProposal.PREFIX)
        assertEquals(listOf(
            ".MainActivity" to (GatewaySignIn.APP_SCHEME to GatewaySignIn.APP_HOST),
            ".MainActivity" to (relay.scheme to relay.host),
        ), opening)
    }
}
