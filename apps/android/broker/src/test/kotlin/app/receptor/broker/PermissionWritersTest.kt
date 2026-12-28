package app.receptor.broker

import app.receptor.broker.agents.AgentPauses
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.risk.Risks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PermissionWritersTest {
    private class Rule(val writes: List<String>, val doors: Set<String>)

    private val rules = listOf(
        Rule(
            listOf(
                "prefs.saveAgent(",
                "prefs.saveAgentIfUnchanged(",
                "prefs.setAbility(",
                "prefs::setAbility",
                "prefs.setAgentAbility(",
                "prefs::setAgentAbility",
                "StoredKey.AgentAbility(",
                "prefs.saveSandboxLimit(",
                "Family.SANDBOX_LIMIT.toKey(",
                "Risks.turnOnAfterOwnerFingerprint(",
                "Risks.turnOffForOwner(",
                "Family.AGENT.toKey(",
            ),
            setOf("OwnerPermissions.kt", "Prefs.kt", "Risks.kt", "Db.kt"),
        ),
        Rule(listOf("Family.AGENT_PAUSED"), setOf("AgentPauses.kt", "Db.kt")),
        Rule(listOf("Family.WIDE_ACCESS"), setOf("Prefs.kt", "Db.kt")),
        Rule(listOf("resumeFromOwner("), setOf("AgentPauses.kt", "AgentResume.kt")),
        Rule(
            listOf("prefs.setPhotoSearch(", "Fixed.PHOTO_SEARCH_SUBJECT", "Fixed.PHOTO_SEARCH_TEXT"),
            setOf("SharedFilesOwner.kt", "Prefs.kt"),
        ),
    )

    @Test fun `only the owner's doors write an agent's mode, abilities, sandbox limit or pause, or a phone switch`() {
        val sources = BrokerSourceTree.broker.listFiles()
        assertTrue(sources.any { it.name == "OwnerPermissions.kt" })
        val writers = rules.flatMap { rule ->
            sources.filter { it.name !in rule.doors }.flatMap { file ->
                val text = file.readText()
                rule.writes.filter { it in text }.map { "${file.name}: $it" }
            }
        }
        assertEquals(emptyList(), writers)
    }
}
