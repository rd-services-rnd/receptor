package app.receptor.broker

import app.receptor.broker.apps.AppAccess
import app.receptor.broker.apps.hasRestrictions
import app.receptor.broker.apps.requireScreenAccess
import app.receptor.broker.storage.Prefs
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import receptor.core.ReceptorJson
import receptor.core.policy.Answer
import receptor.core.prefs.StoredAppRules
import kotlin.test.Test
import kotlin.test.assertFailsWith
import receptor.core.cli.CommandFailure
import kotlin.test.assertEquals

class AppRuleTest {
    private fun parse(stored: String) = StoredAppRules.parse(stored, Prefs.AppRule.serializer()) { error(it) }

    @Test fun aRuleParsesWithOrWithoutItsLastUsedDate() {
        assertEquals(mapOf("p" to Prefs.AppRule(true, 5)), parse("{\"p\":{\"allowed\":true,\"decidedAt\":5}}"))
        assertEquals(mapOf("p" to Prefs.AppRule(true, 5, 9)), parse("{\"p\":{\"allowed\":true,\"decidedAt\":5,\"lastUsed\":9}}"))
    }

    @Test fun anAgentUsingAnAppMakesNoRuleAndOnlyDatesTheOwnersAllowedOne() {
        assertEquals(null, Prefs.AppRule.buildAfterUse(null, 7))
        assertEquals(null, Prefs.AppRule.buildAfterUse(Prefs.AppRule(false, 5), 7))
        assertEquals(Prefs.AppRule(true, 5, 7), Prefs.AppRule.buildAfterUse(Prefs.AppRule(true, 5, 6), 7))
    }

    @Test fun anAnswerToWorkInAnAppSavesARuleOnlyWhenTheOwnerDecided() {
        assertEquals(Prefs.AppRule(true, 7, 7), Prefs.AppRule.buildAfterAnswer(Answer.APPROVED, 7))
        assertEquals(Prefs.AppRule(false, 7), Prefs.AppRule.buildAfterAnswer(Answer.DECLINED, 7))
        assertEquals(null, Prefs.AppRule.buildAfterAnswer(Answer.NO_ANSWER, 7))
    }

    @Test fun aPausedRequestToWorkInAnAppBlocksNothing() {
        assertEquals(null, Prefs.AppRule.buildAfterAnswer(Answer.PAUSED, 7))
    }

    @Test fun anAllowedAppKeepsItsAllowedRuleAHundredDaysAfterItWasLastUsed() {
        val hundredDaysAgo = System.currentTimeMillis() - 100 * 86_400_000L
        val now = hundredDaysAgo + 100 * 86_400_000L
        assertEquals(Prefs.AppRule(true, hundredDaysAgo, now), Prefs.AppRule.buildAfterUse(Prefs.AppRule(true, hundredDaysAgo, hundredDaysAgo), now))
        assertEquals(null, Prefs.AppRule.buildAfterUse(Prefs.AppRule(false, hundredDaysAgo, hundredDaysAgo), now))
    }

    @Test fun anAppTheOwnerAllowsIsAllowedWithTheOwnersDates() {
        assertEquals(Prefs.AppRule(true, 5, 9), Prefs.AppRule.buildAllowedByOwner(5, 9))
    }

    @Test fun bothAllowPathsAndRulesStoredWithoutAccessStartWithAllAccess() {
        val stored = parse("""{"p":{"allowed":true,"decidedAt":5}}""").getValue("p")
        for (rule in listOf(stored, Prefs.AppRule.buildAllowedByOwner(5, 0), requireNotNull(Prefs.AppRule.buildAfterAnswer(Answer.APPROVED, 5)))) {
            assertEquals(listOf(true, true, true), listOf(rule.canRead, rule.canAct, rule.canActWithoutAsking))
            val limited = rule.copy(canRead = false, canAct = false, canActWithoutAsking = false)
            assertEquals(limited.copy(lastUsed = 7), Prefs.AppRule.buildAfterUse(limited, 7))
        }
    }

    @Test fun unsetAppsAllowBothAndEachRestrictionWorksOnItsOwn() {
        val allowed = Prefs.AppRule(true, 5)
        for (read in listOf(true, false)) {
            null.requireScreenAccess(read)
            allowed.requireScreenAccess(read)
            val limited = allowed.copy(canRead = !read, canAct = read)
            limited.requireScreenAccess(!read)
            assertFailsWith<CommandFailure> { limited.requireScreenAccess(read) }
        }
    }

    @Test fun removingAnyRestrictionRestoresAccessForAnyAppAgents() {
        val allowed = Prefs.AppRule(true, 5)
        assertEquals(false, allowed.hasRestrictions)
        AppAccess.entries.forEach { assertEquals(true, it.update(allowed, false).hasRestrictions) }
    }

    @Test fun changingOnePermissionKeepsTheOtherChoicesAndDates() {
        val allowed = Prefs.AppRule(true, 5, 7)
        val limited = AppAccess.READ.update(allowed, false)
        assertEquals(allowed.copy(canRead = false), limited)
        assertEquals(limited.copy(canActWithoutAsking = false), AppAccess.UNASKED.update(limited, false))
        assertEquals(limited.copy(canAct = false), AppAccess.ACT.update(limited, false))
    }

    @Test fun aRuleKeepsItsStoredFieldNames() {
        val encoded = ReceptorJson.encodeToString(MapSerializer(String.serializer(), Prefs.AppRule.serializer()),
            mapOf("p" to Prefs.AppRule(true, 5, 9)))
        assertEquals(mapOf("p" to Prefs.AppRule(true, 5, 9)), parse(encoded))
        assertEquals(listOf("allowed", "decidedAt", "lastUsed", "canRead", "canAct", "canActWithoutAsking"), ReceptorJson.parseToJsonElement(encoded)
            .let { (it as JsonObject).getValue("p") as JsonObject }.keys.toList())
    }
}
