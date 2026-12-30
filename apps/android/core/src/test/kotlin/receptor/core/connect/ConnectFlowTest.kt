package receptor.core.connect

import receptor.core.ReceptorJson
import receptor.core.auth.SignInPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectFlowTest {
    @Test fun missingAndInvalidDestinationsCannotSelectAnApp() {
        val failures = mutableListOf<String>()
        assertEquals(null, ConnectStep.parseSignInReturn(null, failures::add))
        assertTrue(failures.isEmpty())
        assertEquals(null, ConnectStep.parseSignInReturn("OTHER:invalid", failures::add))
        assertEquals(1, failures.size)
    }

    @Test fun onlyAReadyAddressMovesOnAndManagementStaysPut() {
        assertEquals(null, ConnectFlow.readyDestination(ConnectStep.ManageAddress, true))
        assertEquals(null, ConnectFlow.readyDestination(ConnectStep.Choose, false))
        assertEquals(ConnectStep.GatewayClient, ConnectFlow.readyDestination(ConnectStep.Choose, true))
        for (client in ConnectClient.entries) {
            val selected = ConnectStep.SetUpAddress(client, true)
            assertEquals(null, ConnectFlow.readyDestination(selected, false))
            assertEquals(ConnectStep.AddClient(client, true), ConnectFlow.readyDestination(selected, true))
        }
    }

    @Test fun `trying again after turning down another app connects that app, not the one first chosen`() {
        val step = ConnectStep.AddClient(ConnectClient.CLAUDE, isOnComputer = true)
        assertEquals(step.copy(client = ConnectClient.CHATGPT, isReconnect = true), step.toTryAgain("ChatGPT"))
        assertEquals(step.copy(isReconnect = true), step.toTryAgain("Claude"))
        assertEquals(step.copy(isReconnect = true), step.toTryAgain("An unknown app"))
    }

    @Test fun withoutAReceptorAddressEveryClientSetsOneUpFirst() {
        assertEquals(
            ConnectClient.entries.map { ConnectStep.SetUpAddress(it) },
            ConnectClient.entries.map { ConnectFlow.toNextStep(it, hasAddress = false, isReconnect = false) },
        )
    }

    @Test fun withAReceptorAddressEveryClientGoesStraightToItsOwnSteps() {
        assertEquals(
            ConnectClient.entries.map { ConnectStep.AddClient(it) },
            ConnectClient.entries.map { ConnectFlow.toNextStep(it, hasAddress = true, isReconnect = false) },
        )
    }

    @Test fun setUpAndManageAreTheAddressSteps() {
        assertTrue(ConnectStep.SetUpAddress(ConnectClient.CLAUDE).isAddressStep)
        assertTrue(ConnectStep.ManageAddress.isAddressStep)
        assertFalse(ConnectStep.Choose.isAddressStep)
        assertFalse(ConnectStep.AddClient(ConnectClient.CLAUDE).isAddressStep)
        assertFalse(ConnectStep.Tailscale.isAddressStep)
    }

    @Test fun theAddressStepOfAChosenAppOffersNextOnceTheAddressIsReady() {
        assertEquals(
            ConnectClient.entries.map { AddressAction.Next(it, isReconnect = false) },
            ConnectClient.entries.map {
                ConnectFlow.toAddressAction(ConnectStep.SetUpAddress(it), hasClientStepOnStack = true, isAddressReady = true)
            },
        )
    }

    @Test fun managingTheAddressWithNoAppChosenOffersToConnectAnAgentOnceTheAddressIsReady() {
        assertEquals(
            AddressAction.ConnectAnAgent,
            ConnectFlow.toAddressAction(ConnectStep.ManageAddress, hasClientStepOnStack = false, isAddressReady = true),
        )
    }

    @Test fun managingTheAddressFromAnAppsStepsOffersNothingBecauseBackGoesToThoseSteps() {
        assertEquals(
            AddressAction.None,
            ConnectFlow.toAddressAction(ConnectStep.ManageAddress, hasClientStepOnStack = true, isAddressReady = true),
        )
    }

    @Test fun anAddressThatIsNotReadyOffersNothing() {
        val setUp = ConnectStep.SetUpAddress(ConnectClient.CLAUDE)
        assertEquals(AddressAction.None, ConnectFlow.toAddressAction(setUp, hasClientStepOnStack = true, isAddressReady = false))
        listOf(true, false).forEach { hasClient ->
            assertEquals(
                AddressAction.None,
                ConnectFlow.toAddressAction(ConnectStep.ManageAddress, hasClientStepOnStack = hasClient, isAddressReady = false),
            )
        }
    }

    @Test fun stepsThatAreNotTheAddressPageOfferNothing() {
        val others = listOf(ConnectStep.Choose, ConnectStep.AddClient(ConnectClient.CLAUDE), ConnectStep.Tailscale)
        others.forEach { step ->
            listOf(true, false).forEach { hasClient ->
                assertEquals(AddressAction.None, ConnectFlow.toAddressAction(step, hasClientStepOnStack = hasClient, isAddressReady = true), step.toString())
            }
        }
    }

    @Test fun theStepsOfAChosenAppAreTheClientSteps() {
        assertTrue(ConnectStep.SetUpAddress(ConnectClient.CLAUDE).isClientStep)
        assertTrue(ConnectStep.AddClient(ConnectClient.CLAUDE).isClientStep)
        assertFalse(ConnectStep.Choose.isClientStep)
        assertFalse(ConnectStep.ManageAddress.isClientStep)
        assertFalse(ConnectStep.Tailscale.isClientStep)
    }

    @Test fun thePickerDoesNotStartPairingBeforeAnAppIsChosen() {
        assertFalse(ConnectStep.Choose.shouldHoldPairingWindow)
        assertFalse(ConnectStep.GatewayClient.shouldHoldPairingWindow)
        assertFalse(ConnectStep.OtherWays.shouldHoldPairingWindow)
        assertTrue(ConnectStep.SetUpAddress(ConnectClient.CLAUDE).shouldHoldPairingWindow)
        assertTrue(ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true).shouldHoldPairingWindow)
        assertTrue(ConnectStep.Tailscale.shouldHoldPairingWindow)
        assertTrue(ConnectStep.LocalAddress.shouldHoldPairingWindow)
        assertFalse(ConnectStep.ManageAddress.shouldHoldPairingWindow)
    }

    @Test fun reconnectOnTheOwnersAddressReturnsToThatAddress() {
        assertEquals(ConnectStep.WebAddress, ConnectFlow.toReconnectStep("Agent", SignInPath.WebAddress, true))
    }

    @Test fun reconnectWithAReceptorAddressOpensAddClientInReconnectMode() {
        assertEquals(
            ConnectClient.entries.map { ConnectStep.AddClient(it, isReconnect = true) },
            ConnectClient.entries.map { ConnectFlow.toNextStep(it, hasAddress = true, isReconnect = true) },
        )
        assertEquals(
            ConnectClient.entries.map { ConnectStep.SetUpAddress(it, isReconnect = true) },
            ConnectClient.entries.map { ConnectFlow.toNextStep(it, hasAddress = false, isReconnect = true) },
        )
        assertTrue(ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true).isClientStep)
        assertFalse(ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true).isAddressStep)
        assertEquals(
            AddressAction.None,
            ConnectFlow.toAddressAction(ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true), hasClientStepOnStack = true, isAddressReady = true),
        )
    }

    @Test fun theAddressStepOfAReconnectOffersNextToTheReconnectSteps() {
        assertEquals(
            ConnectClient.entries.map { AddressAction.Next(it, isReconnect = true) },
            ConnectClient.entries.map {
                ConnectFlow.toAddressAction(ConnectStep.SetUpAddress(it, isReconnect = true), hasClientStepOnStack = true, isAddressReady = true)
            },
        )
        assertEquals(
            AddressAction.Next(ConnectClient.CLAUDE, isReconnect = false),
            ConnectFlow.toAddressAction(ConnectStep.SetUpAddress(ConnectClient.CLAUDE), hasClientStepOnStack = true, isAddressReady = true),
        )
    }

    @Test fun aSignedOutAgentReconnectsWithTheAppItsClientNameNames() {
        assertEquals(
            ConnectStep.AddClient(ConnectClient.CLAUDE_CODE, isReconnect = true),
            ConnectFlow.toReconnectStep("Claude Code (phone)", SignInPath.ReceptorAddress, hasAddress = true),
        )
        assertEquals(
            ConnectStep.SetUpAddress(ConnectClient.CHATGPT, isReconnect = true),
            ConnectFlow.toReconnectStep("ChatGPT", SignInPath.ReceptorAddress, hasAddress = false),
        )
    }

    @Test fun aSignedOutAgentFromAnUnknownAppReconnectsAsAnotherMcpClient() {
        assertEquals(
            ConnectStep.AddClient(ConnectClient.OTHER, isReconnect = true),
            ConnectFlow.toReconnectStep("MCP Inspector", SignInPath.ReceptorAddress, hasAddress = true),
        )
        assertEquals(
            ConnectStep.SetUpAddress(ConnectClient.OTHER, isReconnect = true),
            ConnectFlow.toReconnectStep("", SignInPath.ReceptorAddress, hasAddress = false),
        )
    }

    @Test fun anAgentThatSignedInOverTailscaleReconnectsOverTailscale() {
        listOf(true, false).forEach { hasAddress ->
            assertEquals(
                ConnectStep.Tailscale,
                ConnectFlow.toReconnectStep("Claude Code", SignInPath.Tailnet("100.64.0.9"), hasAddress),
                "hasAddress=$hasAddress",
            )
        }
    }

    @Test fun anAgentThatSignedInOnThisPhoneReconnectsOnTheTerminalPage() {
        listOf(true, false).forEach { hasAddress ->
            assertEquals(
                ConnectStep.LocalAddress,
                ConnectFlow.toReconnectStep("Claude Code", SignInPath.ThisPhone, hasAddress),
                "hasAddress=$hasAddress",
            )
        }
    }

    @Test fun everyStoredStepNameStillOpensItsStep() {
        val stored = mapOf(
            "choose" to ConnectStep.Choose,
            "other_ways" to ConnectStep.OtherWays,
            "local_address" to ConnectStep.LocalAddress,
            "manage_address" to ConnectStep.ManageAddress,
            "choose_gateway_client" to ConnectStep.GatewayClient,
            "web_address" to ConnectStep.WebAddress,
            "tailscale" to ConnectStep.Tailscale,
        )
        stored.forEach { (name, step) ->
            assertEquals(step, ReceptorJson.decodeFromString(ConnectStep.serializer(), """{"type":"$name"}"""), name)
        }
    }

    @Test fun anAgentOnTheReceptorAddressOrAnUnknownRouteReconnectsThroughItsAppsSteps() {
        val names = ConnectClient.entries.map { it.displayName } + listOf("MCP Inspector", "")
        val paths = listOf(SignInPath.ReceptorAddress, SignInPath.Unknown)
        paths.forEach { path ->
            names.forEach { name ->
                listOf(true, false).forEach { hasAddress ->
                    assertEquals(
                        ConnectFlow.toNextStep(ConnectClient.fromClientName(name), hasAddress, isReconnect = true),
                        ConnectFlow.toReconnectStep(name, path, hasAddress),
                        "$path $name hasAddress=$hasAddress",
                    )
                }
            }
        }
    }

    @Test fun aReconnectThatSetsUpTheAddressFirstStillEndsOnTheReconnectSteps() {
        val setUp = ConnectFlow.toReconnectStep("Claude", SignInPath.ReceptorAddress, hasAddress = false)
        val next = ConnectFlow.toAddressAction(setUp, hasClientStepOnStack = true, isAddressReady = true) as AddressAction.Next
        assertEquals(
            ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true),
            ConnectFlow.toNextStep(next.client, hasAddress = true, isReconnect = next.isReconnect),
        )
    }

    @Test fun theClientStepsSerialiseReconnectAndReadOlderJsonWithoutIt() {
        listOf(
            ConnectStep.SetUpAddress(ConnectClient.CHATGPT, isReconnect = true),
            ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true),
        ).forEach { step ->
            val encoded = ReceptorJson.encodeToString(ConnectStep.serializer(), step)
            assertEquals(step, ReceptorJson.decodeFromString(ConnectStep.serializer(), encoded))
        }
        assertEquals(
            ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = false),
            ReceptorJson.decodeFromString(ConnectStep.serializer(), """{"type":"add_client","client":"CLAUDE"}"""),
        )
        assertEquals(
            ConnectStep.SetUpAddress(ConnectClient.CLAUDE, isReconnect = false),
            ReceptorJson.decodeFromString(ConnectStep.serializer(), """{"type":"set_up_address","client":"CLAUDE"}"""),
        )
    }
}
