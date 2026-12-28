package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AbilityStatusTest {
    private val partCounts = 1..4

    private fun forEachPartCount(check: (Int) -> Unit) = partCounts.forEach(check)

    private fun grants(count: Int, granted: Int): List<PartGrant> =
        List(count) { if (it < granted) PartGrant.GRANTED else PartGrant.MISSING }

    private val part = PartKind.RuntimePermissions(listOf("READ_CONTACTS"))

    private fun status(isChosen: Boolean, grants: List<PartGrant>, isOnThisPhone: Boolean = true) =
        AbilityStatus.build(isOnThisPhone, isChosen, grants.map { GrantPart(part, it) })

    private fun statusWithOptional(required: List<PartGrant>, optional: PartGrant) =
        AbilityStatus.build(isOnThisPhone = true, isChosen = true, required.map { GrantPart(part, it) } + GrantPart(PartKind.ShellAllFiles, optional, isOptional = true))

    @Test
    fun `an ability the owner chose with no access granted needs access`() {
        forEachPartCount { parts -> assertEquals(AbilityStatus.NEEDS_ACCESS, status(true, grants(parts, 0)), "$parts parts") }
    }

    @Test
    fun `an ability the owner chose is on once every part is granted`() {
        forEachPartCount { parts -> assertEquals(AbilityStatus.ON, status(true, grants(parts, parts)), "$parts parts") }
    }

    @Test
    fun `an ability the owner chose with some parts granted is partly on`() {
        forEachPartCount { parts ->
            (1 until parts).forEach { granted ->
                assertEquals(AbilityStatus.PARTLY_ON, status(true, grants(parts, granted)), "$granted of $parts parts")
            }
        }
    }

    @Test
    fun `an ability the owner did not choose is off whatever Android grants`() {
        forEachPartCount { parts ->
            (0..parts).forEach { granted ->
                assertEquals(AbilityStatus.OFF, status(false, grants(parts, granted)), "$granted of $parts parts")
            }
        }
    }

    @Test
    fun `turning an ability on and then granting walks from off to needs access to on`() {
        forEachPartCount { parts ->
            assertEquals(AbilityStatus.OFF, status(false, grants(parts, 0)), "$parts parts")
            assertEquals(AbilityStatus.NEEDS_ACCESS, status(true, grants(parts, 0)), "$parts parts")
            assertEquals(AbilityStatus.ON, status(true, grants(parts, parts)), "$parts parts")
        }
    }

    @Test
    fun `turning an ability off after it was on makes it off even with every part granted`() {
        forEachPartCount { parts ->
            assertEquals(AbilityStatus.ON, status(true, grants(parts, parts)), "$parts parts")
            assertEquals(AbilityStatus.OFF, status(false, grants(parts, parts)), "$parts parts")
        }
    }

    @Test
    fun `access granted before the switch is turned on makes the ability on the moment it is chosen`() {
        forEachPartCount { parts ->
            assertEquals(AbilityStatus.OFF, status(false, grants(parts, parts)), "$parts parts")
            assertEquals(AbilityStatus.ON, status(true, grants(parts, parts)), "$parts parts")
        }
    }

    @Test
    fun `an ability that is not on this phone says so whether or not it was chosen`() {
        forEachPartCount { parts ->
            assertEquals(AbilityStatus.NOT_ON_THIS_PHONE, status(true, grants(parts, parts), isOnThisPhone = false), "$parts parts")
            assertEquals(AbilityStatus.NOT_ON_THIS_PHONE, status(true, grants(parts, 0), isOnThisPhone = false), "$parts parts")
            assertEquals(AbilityStatus.NOT_ON_THIS_PHONE, status(false, grants(parts, 0), isOnThisPhone = false), "$parts parts")
        }
    }

    @Test
    fun `parts the Shell has not reported are checked, not reported as missing`() {
        forEachPartCount { parts ->
            val unknown = List(parts) { PartGrant.UNKNOWN }
            assertEquals(AbilityStatus.CHECKING_ACCESS, status(true, unknown), "$parts parts")
            assertEquals(AbilityStatus.OFF, status(false, unknown), "$parts parts")
        }
    }

    @Test
    fun `a granted part beside an unreported one is partly on`() {
        assertEquals(AbilityStatus.PARTLY_ON, status(true, listOf(PartGrant.GRANTED, PartGrant.UNKNOWN)))
    }

    @Test
    fun `a missing part beside an unreported one needs access`() {
        assertEquals(AbilityStatus.NEEDS_ACCESS, status(true, listOf(PartGrant.MISSING, PartGrant.UNKNOWN)))
    }

    @Test
    fun `an optional part that is missing or unreported leaves an ability on once every required part is granted`() {
        listOf(PartGrant.MISSING, PartGrant.UNKNOWN, PartGrant.GRANTED).forEach { optional ->
            assertEquals(AbilityStatus.ON, statusWithOptional(listOf(PartGrant.GRANTED, PartGrant.GRANTED), optional), optional.name)
        }
    }

    @Test
    fun `a required part still missing beside an optional one needs access`() {
        assertEquals(AbilityStatus.NEEDS_ACCESS, statusWithOptional(listOf(PartGrant.MISSING), PartGrant.MISSING))
        assertEquals(AbilityStatus.PARTLY_ON, statusWithOptional(listOf(PartGrant.GRANTED, PartGrant.MISSING), PartGrant.MISSING))
    }

    @Test
    fun `an optional part granted alone makes the ability partly on`() {
        assertEquals(AbilityStatus.PARTLY_ON, statusWithOptional(listOf(PartGrant.MISSING), PartGrant.GRANTED))
    }

    @Test
    fun `required parts the Shell has not reported are checked even beside a missing optional part`() {
        assertEquals(AbilityStatus.CHECKING_ACCESS, statusWithOptional(listOf(PartGrant.UNKNOWN), PartGrant.MISSING))
    }

    @Test
    fun `only on and partly on can be used by agents`() {
        assertEquals(
            setOf(AbilityStatus.ON, AbilityStatus.PARTLY_ON),
            AbilityStatus.entries.filter { it.isUsable }.toSet(),
        )
        assertTrue(AbilityStatus.ON.isUsable)
        assertFalse(AbilityStatus.NEEDS_ACCESS.isUsable)
    }

    @Test
    fun `only needs access, checking access and partly on still have access left`() {
        assertEquals(
            setOf(AbilityStatus.NEEDS_ACCESS, AbilityStatus.CHECKING_ACCESS, AbilityStatus.PARTLY_ON),
            AbilityStatus.entries.filter { it.hasAccessLeft }.toSet(),
        )
    }

    @Test
    fun `only needs access and partly on can ask Android for the access still missing`() {
        assertEquals(
            setOf(AbilityStatus.NEEDS_ACCESS, AbilityStatus.PARTLY_ON),
            AbilityStatus.entries.filter { it.canAskForAccess }.toSet(),
        )
    }

    @Test
    fun `each status has the fixed word agents read`() {
        assertEquals(
            listOf("not on this phone", "off", "needs access", "checking access", "partly on", "on"),
            AbilityStatus.entries.map { it.agentWord },
        )
    }

    @Test
    fun `an ability the owner switched on can always be switched off even when it is not on this phone`() {
        AbilityStatus.entries.forEach { assertEquals(true, it.canBeSwitched(isOn = true), it.name) }
    }

    @Test
    fun `an off ability can be switched on unless it is not on this phone`() {
        AbilityStatus.entries.forEach { assertEquals(it != AbilityStatus.NOT_ON_THIS_PHONE, it.canBeSwitched(isOn = false), it.name) }
    }
}
