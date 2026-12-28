package receptor.core.auth

import receptor.core.Clock
import receptor.core.Ids
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.GrantPresenter
import receptor.core.wire.Peer
import receptor.core.wire.PeerInstance
import receptor.core.wire.buildFrontInstance
import receptor.core.wire.buildSandboxInstance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CallGrantsTest {
    private var nowMs = 1_000L
    private var fill = 0.toByte()
    private val grants = CallGrants(Clock { nowMs }, Ids({ it.fill(++fill) }, { 0 }))
    private val first = buildFrontInstance("first1")
    private val restarted = buildFrontInstance("second2")
    private val inSandbox = buildSandboxInstance(SandboxSlot.OFFLINE1, "sandbox1")
    private val sandboxRestarted = buildSandboxInstance(SandboxSlot.OFFLINE1, "sandbox2")
    private val sandbox = inSandbox.peer

    private fun createFrontGrant(front: PeerInstance) = grants.create("rg_a", front, GrantPresenter.Instance(front), lifetimeMs = 10_000)

    private fun createSandboxGrant(peer: Peer) = grants.create("rg_a", first, GrantPresenter.AnyInstanceOf(peer, "assigned"), lifetimeMs = 10_000)

    @Test fun aCallGrantResolvesToItsConnectionUntilItIsDeleted() {
        val grant = createFrontGrant(first)
        assertNotEquals("rg_a", grant)
        assertEquals(CallGrants.Resolution.Active("rg_a"), grants.resolve(grant, first))
        grants.delete(grant)
        assertNull(grants.findConnectionGrant(grant))
        assertEquals(CallGrants.Resolution.Ended, grants.resolve(grant, first))
    }

    @Test fun aCallGrantDiesAtTheEndOfItsLifetime() {
        val grant = createFrontGrant(first)
        nowMs += 9_999
        assertEquals("rg_a", grants.findConnectionGrant(grant))
        nowMs += 1
        assertEquals(CallGrants.Resolution.Ended, grants.resolve(grant, first))
    }

    @Test fun aCallGrantWorksOnlyThroughTheInstanceItIsBoundTo() {
        val grant = createFrontGrant(first)
        assertEquals(CallGrants.Resolution.Ended, grants.resolve(grant, restarted))
    }

    @Test fun aGrantIsExtendedOnlyByItsRequesterAndOnlyWhileItLives() {
        val grant = createFrontGrant(first)
        nowMs += 8_000
        assertFalse(grants.extend(grant, restarted, lifetimeMs = 10_000))
        assertTrue(grants.extend(grant, first, lifetimeMs = 10_000))
        nowMs += 9_999
        assertEquals("rg_a", grants.findConnectionGrant(grant))
        nowMs += 1
        assertNull(grants.findConnectionGrant(grant))
        assertFalse(grants.extend(grant, first, lifetimeMs = 10_000))
    }

    @Test fun extendingNeverShortensAGrant() {
        val grant = createFrontGrant(first)
        assertTrue(grants.extend(grant, first, lifetimeMs = 1_000))
        nowMs += 9_999
        assertEquals("rg_a", grants.findConnectionGrant(grant))
    }

    @Test fun eachCallGetsItsOwnGrant() {
        val one = createFrontGrant(first)
        val two = createFrontGrant(first)
        assertNotEquals(one, two)
        grants.delete(one)
        assertEquals("rg_a", grants.findConnectionGrant(two))
    }

    @Test fun onlyALiveConnectionsOwnGrantCanAskForACallGrant() {
        val live = setOf("rg_a")
        val grant = grants.createForLiveConnection("rg_a", first, GrantPresenter.Instance(first), 10_000) { it in live }
        assertEquals("rg_a", grants.findConnectionGrant(grant))
        assertFailsWith<IllegalArgumentException> { grants.createForLiveConnection("rg_closed", first, GrantPresenter.Instance(first), 10_000) { it in live } }
        assertFailsWith<IllegalArgumentException> { grants.createForLiveConnection(grant, first, GrantPresenter.Instance(first), 10_000) { true } }
    }

    @Test fun aConnectionsOwnGrantIsNotAcceptedAsACallGrant() {
        createFrontGrant(first)
        assertNull(grants.findConnectionGrant("rg_a"))
        assertEquals(CallGrants.Resolution.Ended, grants.resolve("rg_a", first))
    }

    @Test fun aCallGetsItsTimeLimitPlusAMinuteAndNoMoreThanTheLongestExec() {
        assertEquals(660_000L, CallGrants.lifetimeMs(600))
        assertEquals(3_660_000L, CallGrants.MAX_LIFETIME_MS)
    }

    @Test fun aFrontGrantCannotBePresentedByASandbox() {
        assertEquals(CallGrants.Resolution.Ended, grants.resolve(createFrontGrant(first), inSandbox))
    }

    @Test fun theFrontCanOnlyStartAnExecInTheAssignmentThatIssuedItsGrant() {
        val old = receptor.core.sandbox.SandboxAssignment(receptor.core.sandbox.SandboxSlot.OFFLINE1, sandbox.uid, "old")
        val next = old.copy(id = "next")
        val grant = grants.create("rg_a", first, GrantPresenter.AnyInstanceOf(old.peer, old.id), lifetimeMs = 10_000)
        assertEquals("rg_a", grants.findSandboxGrant(grant, first, old))
        assertNull(grants.findSandboxGrant(grant, first, next))
    }

    @Test fun aCodeRunningCallsGrantWorksFromAnyInstanceOfItsSandboxAndNowhereElse() {
        val grant = createSandboxGrant(sandbox)
        assertEquals(CallGrants.Resolution.Ended, grants.resolve(grant, first))
        assertEquals(CallGrants.Resolution.Active("rg_a", "assigned"), grants.resolve(grant, inSandbox))
        assertEquals(CallGrants.Resolution.Active("rg_a", "assigned"), grants.resolve(grant, sandboxRestarted))
        assertEquals(CallGrants.Resolution.Ended, grants.resolve(grant, buildSandboxInstance(SandboxSlot.OFFLINE2, "sandbox1")))
        assertEquals(CallGrants.Resolution.Ended, grants.resolve(grant, buildSandboxInstance(SandboxSlot.OFFLINE1, "sandbox1", uid = 10_300)))
    }

    @Test fun aSandboxGrantIsExtendedOnlyByTheFrontThatAskedForIt() {
        val grant = createSandboxGrant(sandbox)
        assertFalse(grants.extend(grant, inSandbox, lifetimeMs = 10_000))
        assertFalse(grants.extend(grant, restarted, lifetimeMs = 10_000))
        assertTrue(grants.extend(grant, first, lifetimeMs = 10_000))
    }

    @Test fun removingASandboxDropsOnlyTheGrantsBoundToIt() {
        val reinstalled = buildSandboxInstance(SandboxSlot.OFFLINE1, "sandbox3", uid = 10_300)
        val forFront = createFrontGrant(first)
        val forSandbox = createSandboxGrant(sandbox)
        val forReinstalled = createSandboxGrant(reinstalled.peer)
        grants.deleteBoundTo(sandbox)
        assertNull(grants.findConnectionGrant(forSandbox))
        assertEquals(CallGrants.Resolution.Active("rg_a"), grants.resolve(forFront, first))
        assertEquals(CallGrants.Resolution.Active("rg_a", "assigned"), grants.resolve(forReinstalled, reinstalled))
    }

    @Test fun aSandboxGrantEndsWhenItsSandboxIsRemoved() {
        val removed = createSandboxGrant(sandbox)
        grants.deleteBoundTo(sandbox)
        assertNull(grants.findConnectionGrant(removed))
    }
}
