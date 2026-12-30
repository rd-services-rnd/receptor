package receptor.core.abilities

import receptor.core.abilities.AbilityId.CONTACTS
import receptor.core.abilities.AbilityId.LOCATION
import receptor.core.abilities.AbilityId.USAGE
import receptor.core.approval.OwnerRequest
import receptor.core.shared.RequestWords
import kotlin.test.Test
import kotlin.test.assertEquals

class PermissionRequestLogTest {
    private val words = RequestWords.parse("to see which apps you've stopped using")

    private fun build(vararg abilities: AbilityId, agent: String = "a", id: String = "r1", atMs: Long = 0) =
        PermissionRequest.build(id, agent, abilities.toSet(), words, atMs)

    private val both = build(USAGE, CONTACTS)
    private val asked = PermissionRequestLog().withRequest(both, 0)

    @Test fun `each agent has one request waiting, and asking for part of it again waits too`() {
        assertEquals(PermissionRequestDecision.Waiting(both), asked.decide(build(USAGE), 1))
        assertEquals(PermissionRequestDecision.Busy, asked.decide(build(USAGE, LOCATION), 1))
        assertEquals(PermissionRequestDecision.Ask(build(LOCATION, agent = "b")), asked.decide(build(LOCATION, agent = "b"), 1))
    }

    @Test fun `a request ends after 24 hours`() {
        assertEquals(listOf(both), asked.listOpen(OwnerRequest.OPEN_MS - 1))
        assertEquals(emptyList(), asked.listOpen(OwnerRequest.OPEN_MS))
        assertEquals(PermissionRequestDecision.Ask(build(LOCATION)), asked.decide(build(LOCATION), OwnerRequest.OPEN_MS))
        val next = build(LOCATION, id = "r2", atMs = OwnerRequest.OPEN_MS)
        assertEquals(listOf(next), asked.withRequest(next, OwnerRequest.OPEN_MS).requests)
    }

    @Test fun `turning everything down keeps that agent quiet for an hour, whatever it asks for`() {
        val declined = asked.withAnswer("r1", setOf(USAGE, CONTACTS), atMs = 10)
        assertEquals(emptyList(), declined.listOpen(11))
        assertEquals(PermissionRequestDecision.Declined(setOf(USAGE, CONTACTS), notAsked = setOf(LOCATION)), declined.decide(build(LOCATION), 11))
        assertEquals(PermissionRequestDecision.Declined(setOf(USAGE, CONTACTS), notAsked = setOf(LOCATION)), declined.decide(build(USAGE, LOCATION), 11))
        assertEquals(PermissionRequestDecision.Declined(setOf(USAGE, CONTACTS)), declined.decide(build(USAGE), 11))
        assertEquals(PermissionRequestDecision.Ask(build(LOCATION, agent = "b")), declined.decide(build(LOCATION, agent = "b"), 11))
        assertEquals(PermissionRequestDecision.Ask(build(USAGE)), declined.decide(build(USAGE), 10 + OwnerRequest.QUIET_AFTER_DECLINE_MS))
    }

    @Test fun `turning part of it down refuses only that part for an hour`() {
        val partly = asked.withAnswer("r1", setOf(CONTACTS), atMs = 10)
        assertEquals(PermissionRequestDecision.Declined(setOf(CONTACTS)), partly.decide(build(CONTACTS), 11))
        assertEquals(PermissionRequestDecision.Ask(build(LOCATION)), partly.decide(build(LOCATION, CONTACTS), 11))
    }

    @Test fun `a request ends once its agent can use everything in it`() {
        assertEquals(asked, asked.withoutMet(1) { _, ability -> ability == USAGE })
        assertEquals(PermissionRequestLog(), asked.withoutMet(1) { agent, _ -> agent == "a" })
        val answered = asked.withAnswer("r1", setOf(CONTACTS), atMs = 1)
        assertEquals(answered, answered.withoutMet(2) { _, _ -> true })
    }

    @Test fun `disconnecting an agent removes only its requests`() {
        val other = build(LOCATION, agent = "b", id = "r2")
        assertEquals(listOf(other), asked.withRequest(other, 0).withoutConnection("a").requests)
    }

    @Test fun `requests are read back as they were stored, and unreadable ones are reported`() {
        val stored = """{"requests":[{"id":"r1","connectionId":"a","abilities":["USAGE","CONTACTS"],"words":"to see which apps you've stopped using","expiresAtMs":86400000,"declined":[]}]}"""
        val failures = mutableListOf<String>()
        assertEquals(stored, asked.toStored())
        assertEquals(asked, PermissionRequestLog.parse(stored, failures::add))
        assertEquals(PermissionRequestLog(), PermissionRequestLog.parse(null, failures::add))
        assertEquals(emptyList(), failures)
        assertEquals(PermissionRequestLog(), PermissionRequestLog.parse("{", failures::add))
        assertEquals(listOf("Invalid stored permission requests"), failures)
    }
}
