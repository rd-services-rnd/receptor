package app.receptor.broker.approval

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.broker.GrantFactsFixtures
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import receptor.core.abilities.AbilityId
import receptor.core.connect.FirstQuestion
import receptor.core.shared.SharedFiles
import receptor.core.shared.SharedItem
import receptor.core.shared.SharedPhoto

class SignInOfferTest {
    private val camera = SharedItem("a1", "Camera", isFolder = true, "content://camera", emptyList())
    private val alreadyShared = SharedItem("b2", "Notes", isFolder = true, "content://notes", listOf("c1"))

    private val getText: (Int, List<Any>) -> String = { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    private fun build(question: FirstQuestion, facts: GrantFacts = GrantFactsFixtures.nothingGranted, files: SharedFiles = SharedFiles()) =
        SignInOffer.build(question, facts, files, getText)

    @Test fun `the photo question offers the picked folder by name, and nothing before one is picked`() {
        val offer = build(FirstQuestion.RECENT_PETS, files = SharedFiles(items = listOf(camera, alreadyShared)))
        assertEquals(SignInOffer(AbilityId.FILES, listOf(camera), listOf("Everything in the Camera folder, including files added later")), offer)
        assertNull(build(FirstQuestion.RECENT_PETS))
    }

    @Test fun `single photos can stand in for the folder`() {
        val photos = listOf(SharedPhoto("p1", "content://1", 1, 1), SharedPhoto("p2", "content://2", 1, 1))
        assertEquals(SignInOffer(AbilityId.FILES, details = listOf("2 selected photos")), build(FirstQuestion.RECENT_PETS, files = SharedFiles(photos = photos)))
    }

    @Test fun `the steps question offers only the health records allowed in Health Connect`() {
        val offer = build(FirstQuestion.RECENT_STEPS, GrantFactsFixtures.facts(health = GrantFactsFixtures.healthAllowed))
        assertEquals(SignInOffer(AbilityId.HEALTH, details = listOf("Step counts only")), offer)
        assertNull(build(FirstQuestion.RECENT_STEPS))
    }

    @Test fun `health records without steps leave the steps question unanswered`() {
        val health = GrantFactsFixtures.healthAllowed
        val withoutSteps = health.copy(chosen = health.chosen.filterNot { "STEPS" in it }.toSet(), held = health.held.filterNot { "STEPS" in it }.toSet())
        assertNull(build(FirstQuestion.RECENT_STEPS, GrantFactsFixtures.facts(health = withoutSteps)))
    }

    @Test fun `the screen time question offers app usage only once Android allows it`() {
        val offer = SignInOffer(AbilityId.USAGE, details = listOf("App use and unlock times"), title = R.string.approval_screen_time)
        assertEquals(offer, build(FirstQuestion.SCREEN_TIME, GrantFactsFixtures.facts(specialAccessOn = setOf(Abilities.Special.USAGE))))
        assertNull(build(FirstQuestion.SCREEN_TIME))
    }

    @Test fun `help me choose offers nothing`() = assertNull(build(FirstQuestion.HELP_ME_CHOOSE))

    @Test fun `the short page is only for an agent that gets nothing else`() {
        val offer = SignInOffer(AbilityId.USAGE)
        assertTrue(offer.isAllOf(setOf(AbilityId.USAGE)))
        assertFalse(offer.isAllOf(setOf(AbilityId.USAGE, AbilityId.HEALTH)))
    }

    @Test fun `the signed text names the ability and every folder it shares`() {
        assertEquals("files a1", SignInOffer(AbilityId.FILES, listOf(camera)).signedText)
    }

    @Test fun `once connected, the Ask page names what that agent was given`() {
        val shared = SignInOffer.build(FirstQuestion.RECENT_PETS, GrantFactsFixtures.nothingGranted, SharedFiles(items = listOf(camera, alreadyShared)), getText) { it.isSharedWith("c1") }
        assertEquals(listOf("Everything in the Notes folder, including files added later"), shared?.details)
    }

    @Test fun `sharing one thing or nothing asks only to connect`() {
        val offer = SignInOffer(AbilityId.USAGE)
        assertTrue(asksOnlyToConnect(offer, setOf(AbilityId.USAGE)))
        assertTrue(asksOnlyToConnect(null, emptySet()))
        assertFalse(asksOnlyToConnect(null, setOf(AbilityId.USAGE)))
        assertFalse(asksOnlyToConnect(offer, setOf(AbilityId.USAGE, AbilityId.HEALTH)))
    }
}
