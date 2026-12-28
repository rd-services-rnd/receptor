package app.receptor.broker

import app.receptor.broker.abilities.AbilitySwitches
import app.receptor.broker.agents.OwnerPermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GrantWalkSourcesTest {
    private val choiceWriters = listOf(
        "PhoneSwitchChange", "AgentChange", "PermissionAsker", "rememberPermissionAsker", "OwnerPermissions", "askPhoneSwitch",
        "AbilitySwitches", "setAbility", "SetAbility", "UseMode", "NarrowTo", "ABILITY_ON", "saveAgent",
    )

    private fun findIn(fileNames: List<String>, names: List<String>): List<String> = fileNames.flatMap { fileName ->
        val file = BrokerSourceTree.get(fileName)
        assertTrue(file.isFile, fileName)
        val text = file.readText()
        names.filter { it in text }.map { "$fileName: $it" }
    }

    @Test fun theWalkAndEveryGrantActionItRunsNeverSaveAnAbilityChoiceOrAMode() {
        assertEquals(emptyList(), findIn(listOf("GrantWalkScreen.kt", "GrantActions.kt", "HealthChooser.kt", "RestrictedAccessSteps.kt"), choiceWriters))
    }

    @Test fun choosingHealthDataNeverOffersToTurnHealthOnOrStartsAGrantFlow() {
        assertEquals(emptyList(), findIn(listOf("HealthChooser.kt"), choiceWriters + "GrantFlow"))
    }

    @Test fun theWalkGuidesRestrictedAccessThroughTheSharedGuideAndHasNoButtonOfItsOwn() {
        val walk = BrokerSourceTree.get("GrantWalkScreen.kt").readText()
        assertTrue("RestrictedAccessGuide" in walk)
        assertEquals(emptyList(), listOf("grants_allow_restricted", "openAppInfo").filter { it in walk })
    }
}
