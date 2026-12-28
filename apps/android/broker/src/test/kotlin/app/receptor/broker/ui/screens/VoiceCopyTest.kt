package app.receptor.broker.ui.screens

import receptor.core.abilities.AbilityId
import app.receptor.broker.GrantFactsFixtures
import app.receptor.broker.BrokerSourceTree
import app.receptor.broker.abilities.Abilities
import receptor.core.features.Features
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.broker.notify.toBurstTitle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import receptor.core.cli.Outbound

class VoiceCopyTest {
    private fun text(id: Int, vararg args: Any) = StringsXml.getText(id).format(*args)

    private fun linesOf(path: String) = BrokerSourceTree.get(path).readLines()

    @Test fun `an expired request says it expired and that nothing was done`() {
        assertEquals("The request from beta expired. Nothing was done.", text(R.string.approval_ran_out, "beta"))
        assertEquals("The request expired. Nothing was done.", text(R.string.approval_ran_out_unnamed))
    }

    @Test fun `the burst notice names the act for each kind of outbound action`() {
        assertEquals(
            listOf(
                "beta sent 6 texts in 5 minutes",
                "beta made 6 calls in 5 minutes",
                "beta replied to 6 notifications in 5 minutes",
                "beta shared 6 files by link in 5 minutes",
                "beta sent 6 trigger events in 5 minutes",
                "beta changed 6 contacts and events in 5 minutes",
            ),
            Outbound.entries.map { text(it.toBurstTitle(), "beta", 6) },
        )
        assertEquals("You weren't asked first.", text(R.string.notify_burst_text))
    }

    @Test fun `the acting pill's confirmation names the agent`() {
        assertEquals("beta is paused. Resume it in Receptor.", text(R.string.pill_paused, "beta"))
    }

    @Test fun `every ability says what the agents it is shared with can do`() {
        assertEquals(
            listOf(
                "Agents you choose can read your notifications as they arrive.",
                "Agents you choose can read the health records you choose in Health Connect.",
                "Agents you choose can see where the phone is now.",
                "Agents you choose can see when a call is in progress.",
                "Agents you choose can read your contacts and calendar events.",
                "Agents you choose can open the photos, folders and files you pick.",
                "Agents you choose can see your screen time and when you used each app.",
                "Agents you choose can read steps, motion, heart rate and Bluetooth events.",
                "Agents you choose can post messages on your phone.",
                "Agents you choose can take and keep photos after a three-second countdown.",
                "Agents you choose can see what's playing, and play, pause, skip or set the media volume.",
            ),
            Abilities.listFor(Features.BASE).map { text(R.string.abilities_share_line, text(it.shares)) },
        )
        assertEquals(
            "Agents you choose can open what you pick, your photos, videos and audio, and files in Downloads and Documents.",
            text(R.string.abilities_share_line, text(Abilities.get(AbilityId.FILES, GrantFactsFixtures.withCode).shares)),
        )
    }

    @Test fun `a risky ability states its level and effect without repeating the switch`() {
        assertFalse("abilities_risk_on" in StringsXml.texts)
        assertEquals("High risk · Agents can type into password fields.", text(R.string.abilities_risk_subtitle, "High", "Agents can type into password fields."))
        assertEquals("Turn on Unlock with your PIN?", text(R.string.abilities_risk_turn_on_ask, "Unlock with your PIN"))
        assertFalse("abilities_risk_turn_on_title" in StringsXml.texts)
        assertEquals(
            "Each one stays on until you turn it off.",
            text(R.string.abilities_risky_intro),
        )
    }

    @Test fun `the end of the grant walk names the state in its title`() {
        assertEquals("Android access is ready", text(R.string.grants_done_title))
        assertEquals("Some abilities still need access", text(R.string.grants_left_title))
        assertFalse("grants_done_line" in StringsXml.texts)
    }

    @Test fun `reminders leave the tap and the button to say what to do`() {
        assertEquals("Its sign-in didn't finish or has ended.", text(R.string.agent_signed_out_text))
    }

    @Test fun `paused Home says agents may need to sign in again after a resume`() {
        assertEquals("Your agent may need to sign in again after you resume.", text(R.string.home_resume_sign_in_one))
        assertEquals("Some agents may need to sign in again after you resume.", text(R.string.home_resume_sign_in_many))
    }

    @Test fun `Android access lines give the scope rather than repeat their control`() {
        assertEquals("Requests appear even when the phone is locked", text(R.string.setup_fullscreen_body))
        assertEquals("Choose which health records agents can read or change.", text(R.string.abilities_health_choose_intro))
        assertFalse("abilities_step_all_the_time" in StringsXml.texts)
    }

    @Test fun signInOnlyOffersToConnectAnInstalledSandbox() {
        assertEquals("Connect", text(R.string.approval_sandbox_reuse_connect))
        assertFalse("approval_sandbox_connect" in StringsXml.texts)
        assertFalse("approval_sandbox_checking" in StringsXml.texts)
    }

    @Test fun `the connected page puts the outcome in its title once`() {
        assertFalse("connect_connected" in StringsXml.texts)
        val connect = BrokerSourceTree.get("Connect.kt").readText()
        val connected = connect.substringAfter("internal fun Connected(").substringBefore("\n}\n")
        assertEquals(1, Regex("R.string.connect_is_connected").findAll(connected).count())
        assertFalse("Glyphs.tick" in connected)
    }

    @Test fun `choosing no abilities still leaves a working button`() {
        val without = linesOf("SetupShare.kt").single { "SetupFlow.ShareButton.CONTINUE_WITHOUT_SHARING ->" in it }
        assertTrue("onNext" in without)
        assertFalse("setup_turn_on_abilities_none" in StringsXml.texts)
    }
}
