package app.receptor.broker

import app.receptor.broker.modules.GuideAccess
import app.receptor.broker.modules.ReviewedGuide
import receptor.core.modules.ModuleChange
import receptor.core.modules.ModuleDeclaration
import receptor.core.policy.AgentMode
import receptor.core.skills.Guide
import receptor.core.protocol.ProtocolFiles
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModuleGuidesTest {
    @Test fun everyLiveTopicHasOneContractUri() {
        val topics = Guide.general + ReviewedGuide.entries.map { it.topic }
        val expected = topics.associateWith { "skill://receptor-$it/SKILL.md" }
        val pinned = ProtocolFiles.getObject("mcp-skills.json").getValue("topics").jsonObject
        assertEquals(expected, pinned.mapValues { it.value.jsonPrimitive.content })
    }

    @Test fun reviewedAssetsMatchTheirDeclarationsAndRequireFreshApproval() {
        for ((guide, folder) in mapOf(
            ReviewedGuide.SCREEN to "modules/screen",
            ReviewedGuide.PIN to "modules/pin",
            ReviewedGuide.TEXTS to "modules/sms",
            ReviewedGuide.PLACES to "modules/places",
            ReviewedGuide.CODE to "runtime",
        )) {
            val root = File("../$folder/src/main")
            val json = root.resolve("res/raw/module.json").readText()
            val current = ModuleDeclaration.parse(json)
            val entry = current.guides.single()
            assertEquals(guide.standard.version, entry.target)
            val bytes = root.resolve("assets/" + Guide.asset(guide.topic)).readBytes()
            assertTrue(entry.matches(Guide.parse(guide.topic, bytes)))
            assertFalse(entry.matches(Guide.parse(guide.topic, bytes + 10.toByte())))
            val old = ModuleDeclaration.parse(json.lines().filterNot { it.contains("\"guides\"") }.joinToString("\n"))
            assertTrue(ModuleChange.compare(old, current).needsSettingsReview)
            assertFails { ModuleDeclaration.parse(json.replace(entry.digest, "bad")) }
            assertFails { ModuleDeclaration.parse(json.replace(entry.topic + "\", \"interface", "../bad\", \"interface")) }
            assertFails { ModuleDeclaration.parse(json.replace("\"size\": ${entry.size}", "\"size\": 8193")) }
        }
    }

    @Test fun grantsAndModeBothLimitTheGuides() {
        val read = AgentMode.READ_ONLY.settings
        val act = AgentMode.CAREFUL.settings
        val all = GuideAccess(true, true, true, true, true)
        assertTrue(ReviewedGuide.PLACES.canRead(read, all))
        assertFalse(ReviewedGuide.PLACES.canRead(act, all.copy(places = false)))
        assertTrue(ReviewedGuide.SCREEN.canRead(read, all))
        assertFalse(ReviewedGuide.PIN.canRead(read, all))
        assertFalse(ReviewedGuide.PIN.canRead(act, all.copy(screen = false)))
        assertTrue(ReviewedGuide.PIN.canRead(act, all))
        assertFalse(ReviewedGuide.TEXTS.canRead(read, all.copy(readTexts = false)))
        assertTrue(ReviewedGuide.TEXTS.canRead(act, all.copy(readTexts = false)))
        assertFalse(ReviewedGuide.CODE.canRead(act, all))
        assertFalse(ReviewedGuide.CODE.canRead(AgentMode.TRUSTED.settings, all.copy(sandbox = false)))
        assertTrue(ReviewedGuide.CODE.canRead(AgentMode.TRUSTED.settings, all))
    }
}
