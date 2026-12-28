package receptor.core.protocol

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.policy.AgentMode
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeChoice
import kotlin.test.Test
import kotlin.test.assertEquals

class ProtocolAgentModesTest {
    private val pinned = ProtocolFiles.getObject("agent-modes.json")

    @Test fun theModeKeysAreTheProtocolsInLadderOrder() {
        assertEquals(pinned.getValue("modes").jsonArray.map { it.jsonPrimitive.content }, AgentMode.entries.map { it.key })
        assertEquals(pinned.getValue("custom").jsonPrimitive.content, ModeChoice.CUSTOM_KEY)
    }

    @Test fun theCodeValuesAreTheProtocols() {
        assertEquals(pinned.getValue("code").jsonArray.map { it.jsonPrimitive.content }, CodeAccess.entries.map { it.key })
    }

    @Test fun theInternetValuesAreTheProtocolsInOrderFromNarrowest() {
        assertEquals(pinned.getValue("internet").jsonArray.map { it.jsonPrimitive.content }, InternetAccess.entries.map { it.key })
    }

    @Test fun statusReportsTheModeCodeAndInternetUnderTheProtocolsKeys() {
        val keys = pinned.getValue("statusKeys").jsonObject.mapValues { it.value.jsonPrimitive.content }
        assertEquals(
            mapOf("mode" to ModeChoice.STATUS_KEY, "code" to CodeAccess.STATUS_KEY, "internet" to InternetAccess.STATUS_KEY),
            keys,
        )
    }
}
