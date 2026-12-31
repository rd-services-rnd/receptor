package app.receptor.broker.ui

import receptor.core.abilities.AbilityId
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class NavTest {
    @Test fun choosingTheOpenTabAgainAsksItToScrollToTheTopAndChoosingAnotherOpensIt() {
        val nav = Nav()
        nav.openTab(MainTab.ABILITIES)
        assertEquals(Route.Abilities, nav.current)
        assertEquals(0, nav.tabReselections)
        nav.openTab(MainTab.ABILITIES)
        assertEquals(Route.Abilities, nav.current)
        assertEquals(1, nav.tabReselections)
    }

    @Test fun leavingConnectDuringSetupResetsTheStackToHome() {
        val nav = Nav()
        nav.push(Route.Setup)
        nav.push(Route.Connect(ConnectStep.OtherWays))
        nav.push(Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE)))
        nav.leaveConnect()
        assertEquals(listOf(Route.Home), nav.stack.toList())
    }

    @Test fun leavingConnectReturnsToTheScreenThatOpenedIt() {
        val nav = Nav()
        nav.push(Route.Connections)
        nav.push(Route.Connect(ConnectStep.OtherWays))
        nav.push(Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE)))
        nav.leaveConnect()
        assertEquals(listOf(Route.Home, Route.Connections), nav.stack.toList())
    }

    @Test fun openingAnAgentFromAllowedSitesReturnsToItsPageInsteadOfStackingAnotherOne() {
        val nav = Nav()
        nav.push(Route.Connections)
        nav.push(Route.Connection("a"))
        nav.push(Route.Custom("a"))
        nav.push(Route.AllowedSites)
        nav.pushOrReturnTo(Route.Connection("a"))
        assertEquals(listOf(Route.Home, Route.Connections, Route.Connection("a")), nav.stack.toList())
    }

    @Test fun openingAnAgentFromAllowedSitesPushesItWhenItIsNotOnTheStack() {
        val nav = Nav()
        nav.push(Route.AllowedSites)
        nav.pushOrReturnTo(Route.Connection("a"))
        assertEquals(listOf(Route.Home, Route.AllowedSites, Route.Connection("a")), nav.stack.toList())
    }

    @Test fun editingSitesFromAnAgentThatCameFromAllowedSitesReturnsToTheSameAllowedSitesPage() {
        val nav = Nav()
        nav.push(Route.AllowedSites)
        nav.pushOrReturnTo(Route.Connection("a"))
        nav.push(Route.Custom("a"))
        nav.pushOrReturnTo(Route.AllowedSites)
        assertEquals(listOf(Route.Home, Route.AllowedSites), nav.stack.toList())
    }

    @Test fun eachVisitToTheGrantWalkHasItsOwnSavedStateSoAnEarlierVisitsSkipsAreGone() {
        val nav = Nav()
        nav.pushGrantWalk()
        val first = nav.current.toSavedStateKey()
        nav.pop()
        nav.pushGrantWalk()
        assertNotEquals(first, nav.current.toSavedStateKey())
    }

    @Test fun aVisitKeepsTheSameSavedStateWhileItStaysOnTheStack() {
        val nav = Nav()
        nav.pushGrantWalk()
        val walk = nav.current
        nav.push(Route.Settings)
        nav.pop()
        assertEquals(walk, nav.current)
        assertEquals(walk.toSavedStateKey(), nav.current.toSavedStateKey())
    }

    @Test fun openingTheWalkWhileItIsAlreadyOpenDoesNotStackASecondOne() {
        val nav = Nav()
        nav.pushGrantWalk()
        nav.pushGrantWalk()
        assertEquals(listOf(Route.Home, nav.current), nav.stack.toList())
    }

    @Test fun reopeningAndroidAccessDoesNotRestoreAnEarlierGrantRequest() {
        val nav = Nav()
        nav.pushAndroidAccess(AbilityId.LOCATION)
        val first = nav.current.toSavedStateKey()
        nav.pop()
        nav.pushAndroidAccess(AbilityId.LOCATION)
        assertNotEquals(first, nav.current.toSavedStateKey())
    }

    @Test fun otherRoutesKeepTheirSavedStateKeys() {
        assertEquals("Mode(connectionId=c1)", Route.Mode("c1").toSavedStateKey())
        assertEquals("Ability(id=${AbilityId.SCREEN})", Route.Ability(AbilityId.SCREEN).toSavedStateKey())
        assertEquals("Connection(connectionId=c1)", Route.Connection("c1").toSavedStateKey())
        assertEquals("AgentAbility(id=${AbilityId.SCREEN}, connectionId=c1)", Route.AgentAbility(AbilityId.SCREEN, "c1").toSavedStateKey())
        assertEquals("Activity(filter=all, connectionId=c1)", Route.Activity(connectionId = "c1").toSavedStateKey())
    }

    @Test fun eachClientsStepsKeepTheirOwnSavedState() {
        val keys = ConnectClient.entries.map { Route.Connect(ConnectStep.AddClient(it)).toSavedStateKey() }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun revisitingClientOrTailscaleConnectGetsANewEntryKeyAndQueuesRemovalOfOldOne() {
        val nav = Nav()
        nav.push(Route.Connect(ConnectStep.OtherWays))
        nav.push(Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE)))
        val firstClientKey = nav.currentEntry.toSavedStateKey()
        nav.leaveConnect()
        assertEquals(2, nav.drainRemovedEntryIds().size)

        nav.push(Route.Connect(ConnectStep.OtherWays))
        nav.push(Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE)))
        assertNotEquals(firstClientKey, nav.currentEntry.toSavedStateKey())

        nav.push(Route.Connect(ConnectStep.Tailscale))
        val firstTailscaleKey = nav.currentEntry.toSavedStateKey()
        nav.pop()
        assertEquals(listOf(firstTailscaleKey.toLong()), nav.drainRemovedEntryIds())

        nav.push(Route.Connect(ConnectStep.Tailscale))
        assertNotEquals(firstTailscaleKey, nav.currentEntry.toSavedStateKey())
    }

    @Test fun replaceNeverOverwritesHomeAndPreventsModeCustomPingPong() {
        val atHome = Nav()
        atHome.replace(Route.Settings)
        assertEquals(listOf(Route.Home, Route.Settings), atHome.stack.toList())

        val modeCustom = Nav()
        modeCustom.push(Route.Connection("c1"))
        modeCustom.push(Route.Mode("c1"))
        modeCustom.replace(Route.Custom("c1"))
        assertEquals(listOf(Route.Home, Route.Connection("c1"), Route.Custom("c1")), modeCustom.stack.toList())
        assertFalse(modeCustom.back)

        modeCustom.replace(Route.Mode("c1"))
        assertEquals(listOf(Route.Home, Route.Connection("c1"), Route.Mode("c1")), modeCustom.stack.toList())
        modeCustom.replace(Route.Custom("c1"))
        assertTrue(modeCustom.pop())
        assertEquals(listOf(Route.Home, Route.Connection("c1")), modeCustom.stack.toList())
    }

    @Test fun replacePopsInsteadOfLeavingAdjacentDuplicateRoutes() {
        val nav = Nav()
        nav.push(Route.Mode("c1"))
        nav.push(Route.Custom("c1"))
        nav.replace(Route.Mode("c1"))
        assertEquals(listOf(Route.Home, Route.Mode("c1")), nav.stack.toList())
        assertTrue(nav.back)
    }

    @Test fun systemBackOnTheFirstPageOfAFirstLaunchLeavesTheApp() {
        val nav = Nav()
        assertFalse(nav.canSystemBack(canLeaveSetup = false))
        nav.reset(Route.Setup)
        assertFalse(nav.canSystemBack(canLeaveSetup = false))
        assertTrue(nav.canSystemBack(canLeaveSetup = true))

        nav.push(Route.Updates)
        assertTrue(nav.canSystemBack(canLeaveSetup = false))
    }

    @Test fun previewNavReadsLiveStackWithoutAllowingMutations() {
        val nav = Nav()
        nav.push(Route.Setup)
        nav.push(Route.Connect(ConnectStep.OtherWays))
        val preview = nav.asPreview()
        assertTrue(preview.isInSetup())
        assertEquals(nav.stack, preview.stack)

        preview.push(Route.Settings)
        preview.replace(Route.About)
        preview.reset(Route.Home)
        preview.leaveConnect()
        preview.pushAddress()
        preview.pushGrantWalk()
        preview.pushAndroidAccess(AbilityId.SCREEN)
        assertFalse(preview.pop())
        assertFalse(preview.restoreFromJson(nav.saveToJson()) {})
        assertEquals(emptyList(), preview.drainRemovedEntryIds())

        assertEquals(listOf(Route.Home, Route.Setup, Route.Connect(ConnectStep.OtherWays)), nav.stack.toList())
    }

    @Test fun allRoutesRoundTripThroughJsonAndPreserveMonotonicCounters() {
        val allRoutes = listOf(
            Route.Home,
            Route.Setup,
            Route.Connections,
            Route.Connection("c1=a,b:c"),
            Route.Connect(ConnectStep.OtherWays),
            Route.Connect(ConnectStep.LocalAddress),
            Route.Connect(ConnectStep.ManageAddress),
            Route.Connect(ConnectStep.Tailscale),
            Route.Reach(ReachPath.TAILNET),
            Route.Reach(ReachPath.PUBLIC),
            Route.Abilities,
            Route.People,
            Route.HiddenApps,
            Route.AppPage("com.example.app"),
            Route.AllowedSites,
            Route.NeverAllowed,
            Route.Mode("conn:1"),
            Route.Custom("conn:2"),
            Route.Activity(),
            Route.Activity(filter = "look", connectionId = "null"),
            Route.Settings,
            Route.Updates,
            Route.Diagnostics,
            Route.ConnectionHistory,
            Route.About,
        ) + ConnectClient.entries.flatMap { client ->
            listOf(
                Route.Connect(ConnectStep.AddClient(client)),
                Route.Connect(ConnectStep.AddClient(client, isReconnect = true)),
            )
        } + AbilityId.entries.flatMap { ability ->
            listOf(
                Route.Ability(ability),
                Route.AgentAbility(ability, "agent-$ability"),
            )
        }

        val nav = Nav()
        allRoutes.drop(1).forEach { nav.push(it) }
        nav.pushGrantWalk()
        nav.pop()
        nav.pushGrantWalk()
        nav.pushAndroidAccess(AbilityId.NOTIFICATIONS)

        val savedJson = nav.saveToJson()
        val restored = Nav()
        val failures = mutableListOf<String>()
        assertTrue(restored.restoreFromJson(savedJson, failures::add))
        assertTrue(failures.isEmpty())
        assertEquals(nav.entries, restored.entries)
        assertEquals(nav.removedEntryIds, restored.removedEntryIds)

        val walkBefore = restored.entries.first { it.route is Route.GrantWalk }.toSavedStateKey()
        val accessBefore = restored.currentEntry.toSavedStateKey()
        restored.pop()
        restored.pop()
        restored.pushGrantWalk()
        assertNotEquals(walkBefore, restored.currentEntry.toSavedStateKey())
        assertEquals(Route.GrantWalk(3), restored.current)
        restored.pushAndroidAccess(AbilityId.NOTIFICATIONS)
        assertNotEquals(accessBefore, restored.currentEntry.toSavedStateKey())
        assertEquals(Route.AndroidAccess(AbilityId.NOTIFICATIONS, 2), restored.current)
    }

    @Test fun corruptSavedJsonLeavesStackUntouchedAndLogsFailure() {
        val nav = Nav()
        nav.push(Route.Settings)
        val failures = mutableListOf<String>()
        assertFalse(nav.restoreFromJson("not valid json", failures::add))
        assertEquals(listOf("Invalid saved navigation snapshot"), failures)
        assertEquals(listOf(Route.Home, Route.Settings), nav.stack.toList())

        val badRouteFailures = mutableListOf<String>()
        val badRouteJson = """{"entries":[{"id":1,"route":"{\"type\":\"home\"}"},{"id":2,"route":"{}"}],"nextEntryId":3}"""
        assertFalse(nav.restoreFromJson(badRouteJson, badRouteFailures::add))
        assertEquals(listOf("Invalid saved navigation stack"), badRouteFailures)
        assertEquals(listOf(Route.Home, Route.Settings), nav.stack.toList())
    }

    @Test fun `the address page opens once and keeps what is beneath it`() {
        val nav = Nav()
        val manage = Route.Connect(ConnectStep.ManageAddress)
        nav.push(Route.Connections)
        nav.pushAddress()
        nav.push(Route.Setup)
        nav.pushAddress()
        assertEquals(listOf(Route.Home, Route.Connections, manage), nav.stack.toList())
        assertTrue(nav.back)
        assertEquals(1, nav.drainRemovedEntryIds().size)
    }

    @Test fun `a saved page this version no longer has isn't restored`() {
        for (route in listOf("""{"type":"connect"}""", """{"type":"connect","step":{"type":"choose"}}""", """{"type":"reconnect_in_app","connectionId":"a"}""")) {
            assertEquals(null, Nav.decodeRoute(route), route)
        }
    }

    @Test fun `every saved connect page opens`() {
        val saved = mapOf(
            """{"type":"connect","step":{"type":"local_address"}}""" to Route.Connect(ConnectStep.LocalAddress),
            """{"type":"connect","step":{"type":"other_ways"}}""" to Route.Connect(ConnectStep.OtherWays),
            """{"type":"connect","step":{"type":"web_address"}}""" to Route.Connect(ConnectStep.WebAddress),
            """{"type":"connect","step":{"type":"tailscale"}}""" to Route.Connect(ConnectStep.Tailscale),
            """{"type":"add_relay"}""" to Route.AddRelay(),
            """{"type":"reach","path":"TAILNET"}""" to Route.Reach(ReachPath.TAILNET),
            """{"type":"reach","path":"PUBLIC"}""" to Route.Reach(ReachPath.PUBLIC),
        )
        saved.forEach { (raw, route) -> assertEquals(route, Nav.decodeRoute(raw), raw) }
    }

    @Test fun `choosing a tab replaces the last one and leaves Home beneath`() {
        val nav = Nav()
        nav.openTab(MainTab.ABILITIES)
        nav.openTab(MainTab.ACTIVITY)
        assertEquals(listOf(Route.Home, Route.Activity()), nav.stack.toList())
        assertEquals(listOf(MainTab.HOME, MainTab.ACTIVITY), nav.pages.map { it.tab })
        assertTrue(nav.pop())
        assertEquals(listOf(Route.Home), nav.stack.toList())
    }

    @Test fun `choosing the open tab again keeps the page and what it remembers`() {
        val nav = Nav()
        nav.openTab(MainTab.ACTIVITY)
        val open = nav.currentEntry
        nav.openTab(MainTab.ACTIVITY)
        assertEquals(open, nav.currentEntry)
    }

    @Test fun `Activity opened over setup or another page has a way back instead of tabs`() {
        for (below in listOf(Route.Setup, Route.Settings, Route.Connection("a"))) {
            val nav = Nav()
            nav.push(below)
            nav.push(Route.Activity())
            assertEquals(null, nav.pages.last().tab)
            assertTrue(nav.pop())
            assertEquals(below, nav.current)
        }
    }

    @Test fun `one agent's activity is a page, not the Activity tab`() {
        val nav = Nav()
        nav.push(Route.Activity(connectionId = "a"))
        assertEquals(null, nav.pages.last().tab)
    }
}
