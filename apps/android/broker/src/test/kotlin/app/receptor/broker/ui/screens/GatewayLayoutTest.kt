package app.receptor.broker.ui.screens

import app.receptor.broker.remote.LinkCodeState
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.connect.ConnectStep
import receptor.core.connection.RelayChoice
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayProgress
import receptor.core.wire.RuntimeHeartbeat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import app.receptor.broker.ui.screens.connect.GatewayLayout
import app.receptor.broker.ui.screens.connect.LinkCodeOffer

class GatewayLayoutTest {
    @Test fun onlyAConfirmedLinkDisplaysTheVerifiedAccount() {
        val label = "owner@example.com"
        val account = receptor.core.gateway.GatewayAccount.parse(label)
        assertEquals(label, GatewayLayout.accountLabel(RuntimeHeartbeat.HOSTED_ASLEEP, account))
        assertEquals(null, GatewayLayout.accountLabel(RuntimeHeartbeat.HOSTED_ASLEEP, null))
        assertEquals(null, GatewayLayout.accountLabel(RuntimeHeartbeat.HOSTED_CONNECTING, account))
        assertEquals(null, GatewayLayout.accountLabel(RuntimeHeartbeat.HOSTED_NOT_LINKED, account))
    }

    @Test fun `the phone reads connected once its address is ready, and connecting while it is on its way back`() {
        assertEquals("Connected", StringsXml.getText(checkNotNull(GatewayLayout.phoneStateText(GatewayProgress.Ready))))
        assertEquals("Connecting\u2026", StringsXml.getText(checkNotNull(GatewayLayout.phoneStateText(GatewayProgress.GettingAddress))))
    }

    @Test fun `a problem with its own line is not also given a connection state`() {
        for (progress in notReady - GatewayProgress.GettingAddress + GatewayProgress.NotLinked + GatewayProgress.Hidden) {
            assertEquals(null, GatewayLayout.phoneStateText(progress), progress.toString())
        }
    }

    @Test fun `only an address on Receptor's own servers is called a Receptor address`() {
        assertEquals("Receptor address", StringsXml.getText(GatewayLayout.addressLabel(RelayChoice.RECEPTOR_GATEWAY)))
        assertEquals("Address", StringsXml.getText(GatewayLayout.addressLabel("https://relay.example.test")))
    }

    private val notReady = listOf(
        GatewayProgress.GettingAddress,
        GatewayProgress.Off,
        GatewayProgress.Failed("boom"),
        GatewayProgress.GivingUp,
        GatewayProgress.GivenUp,
        GatewayProgress.Paused,
        GatewayProgress.ShellStartFailed,
        GatewayProgress.ShellStopped,
    )

    private fun decide(
        isSettingUp: Boolean,
        progress: GatewayProgress,
        isReady: Boolean,
        linkCodeState: LinkCodeState = LinkCodeState.None,
        isGivingUp: Boolean = false,
    ) = GatewayLayout.decide(isSettingUp, progress, isReady, isGivingUp, linkCodeState)

    @Test fun `setting up a ready address hides link code and give up`() {
        assertEquals(
            GatewayLayout(LinkCodeOffer.Hidden, isGiveUpOffered = false),
            decide(isSettingUp = true, GatewayProgress.Ready, isReady = true),
        )
    }

    @Test fun `setting up an address that is still getting one offers give up`() {
        assertTrue(decide(isSettingUp = true, GatewayProgress.GettingAddress, isReady = true).isGiveUpOffered)
        assertTrue(decide(isSettingUp = true, GatewayProgress.GettingAddress, isReady = false).isGiveUpOffered)
    }

    @Test fun `setting up an address whose shell failed to start offers give up`() {
        assertTrue(decide(isSettingUp = true, GatewayProgress.ShellStartFailed, isReady = true).isGiveUpOffered)
    }

    @Test fun `setting up an address in any state but ready offers give up and hides link code`() {
        for (progress in notReady) {
            for (isReady in listOf(true, false)) {
                assertEquals(
                    GatewayLayout(LinkCodeOffer.Hidden, isGiveUpOffered = true),
                    decide(isSettingUp = true, progress, isReady),
                    "$progress, isReady=$isReady",
                )
            }
        }
    }

    @Test fun `managing a ready address offers collapsed link code and give up`() {
        assertEquals(
            GatewayLayout(LinkCodeOffer.Disclosure(isCollapsed = true), isGiveUpOffered = true),
            decide(isSettingUp = false, GatewayProgress.Ready, isReady = true),
        )
    }

    @Test fun `managing a ready address auto-expands link code when asking or answered`() {
        val activeStates = listOf(
            LinkCodeState.Asking,
            LinkCodeState.Answered(GatewayLinkCode.Failed, 1_000L),
            LinkCodeState.Answered(GatewayLinkCode.Issued("123456", 600L), 1_000L),
        )
        for (state in activeStates) {
            assertEquals(
                GatewayLayout(LinkCodeOffer.Disclosure(isCollapsed = false), isGiveUpOffered = true),
                decide(isSettingUp = false, GatewayProgress.Ready, isReady = true, linkCodeState = state),
            )
        }
    }

    @Test fun `a server with one account offers no other account, but keeps a code that is already open`() {
        fun decideOnOneAccount(state: LinkCodeState) =
            GatewayLayout.decide(isSettingUp = false, GatewayProgress.Ready, isReady = true, isGivingUp = false, state, hasSeparateAccounts = false).linkCode
        assertEquals(LinkCodeOffer.Hidden, decideOnOneAccount(LinkCodeState.None))
        assertEquals(LinkCodeOffer.Disclosure(isCollapsed = false), decideOnOneAccount(LinkCodeState.Asking))
    }

    @Test fun `managing an address in any state but ready hides link code and offers give up`() {
        for (progress in notReady) {
            assertEquals(
                GatewayLayout(LinkCodeOffer.Hidden, isGiveUpOffered = true),
                decide(isSettingUp = false, progress, isReady = false),
                progress.toString(),
            )
        }
    }

    @Test fun `an address that is not chosen never offers give up`() {
        for (isSettingUp in listOf(true, false)) {
            assertFalse(decide(isSettingUp, GatewayProgress.Hidden, isReady = false).isGiveUpOffered)
        }
    }

    @Test fun `an address that failed or stalled before it had a URL still offers give up`() {
        val beforeAnyUrl = listOf(GatewayProgress.GettingAddress, GatewayProgress.Failed("boom"), GatewayProgress.Off, GatewayProgress.ShellStopped)
        for (isSettingUp in listOf(true, false)) {
            for (progress in beforeAnyUrl) {
                assertTrue(decide(isSettingUp, progress, isReady = false).isGiveUpOffered, "$progress")
            }
        }
    }

    @Test fun `a give up already under way hides give up`() {
        for (isSettingUp in listOf(true, false)) {
            for (progress in notReady) {
                assertFalse(decide(isSettingUp, progress, isReady = false, isGivingUp = true).isGiveUpOffered, "$progress")
            }
        }
    }

    @Test fun `an address is ready when it is chosen, not being given up, has a URL and has not failed`() {
        assertTrue(GatewayLayout.isReady(isChosen = true, isGivingUp = false, hasUrl = true, RuntimeHeartbeat.HOSTED_ASLEEP))
        assertTrue(GatewayLayout.isReady(isChosen = true, isGivingUp = false, hasUrl = true, RuntimeHeartbeat.HOSTED_CONNECTING))
        assertFalse(GatewayLayout.isReady(isChosen = false, isGivingUp = false, hasUrl = true, RuntimeHeartbeat.HOSTED_ASLEEP))
        assertFalse(GatewayLayout.isReady(isChosen = true, isGivingUp = true, hasUrl = true, RuntimeHeartbeat.HOSTED_ASLEEP))
        assertFalse(GatewayLayout.isReady(isChosen = true, isGivingUp = false, hasUrl = false, RuntimeHeartbeat.HOSTED_ASLEEP))
        assertFalse(GatewayLayout.isReady(isChosen = true, isGivingUp = false, hasUrl = true, RuntimeHeartbeat.HOSTED_FAILED))
    }

    @Test fun `an address the relay says is not linked offers linking again and give up, whether setting up or managing`() {
        for (isSettingUp in listOf(true, false)) {
            for (linkCodeState in listOf(LinkCodeState.None, LinkCodeState.Asking)) {
                assertEquals(
                    GatewayLayout(LinkCodeOffer.LinkAgain, isGiveUpOffered = true),
                    decide(isSettingUp, GatewayProgress.NotLinked, isReady = false, linkCodeState),
                    "isSettingUp=$isSettingUp, $linkCodeState",
                )
            }
        }
    }

    @Test fun `Connect links to managing an address that isn't working, and only the address page removes it`() {
        val notLinked = decide(isSettingUp = false, GatewayProgress.NotLinked, isReady = false)
        assertTrue(notLinked.isManageOffered(ConnectStep.Choose))
        assertFalse(notLinked.isManageOffered(ConnectStep.ManageAddress))
        assertFalse(decide(isSettingUp = false, GatewayProgress.Hidden, isReady = false).isManageOffered(ConnectStep.Choose))
    }

    @Test fun `an address the relay says is not linked is never ready, even with a URL`() {
        assertFalse(GatewayLayout.isReady(isChosen = true, isGivingUp = false, hasUrl = true, RuntimeHeartbeat.HOSTED_NOT_LINKED))
    }

    @Test fun `the unlinked address shows its status and offers to link the phone again`() {
        assertEquals("This phone isn't linked any more.", StringsXml.getText(R.string.connect_gateway_not_linked))
        assertEquals("Link this phone again", StringsXml.getText(R.string.connect_gateway_link_again))
        assertEquals("Receptor address: not linked to your account", StringsXml.getText(R.string.settings_check_address_not_linked).format("Receptor address"))
    }

    @Test fun `gateway copy is concise without repeated sign-in instructions`() {
        assertTrue("connect_gateway_about" !in StringsXml.texts)
        assertEquals("Switch account", StringsXml.getText(R.string.connect_gateway_link_other_account))
        assertEquals("This phone moves to the new account.", StringsXml.getText(R.string.connect_transfer_warning))
        assertTrue("connect_gateway_sign_in_about" !in StringsXml.texts)
    }
}
