package receptor.core.events

import receptor.core.abilities.AbilityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventKindTest {
    @Test fun `every event type keeps its name, its need and its owning ability`() {
        assertEquals(
            listOf(
                Triple("notification.posted", "notification access", AbilityId.NOTIFICATIONS),
                Triple("notification.removed", "notification access", AbilityId.NOTIFICATIONS),
                Triple("sms.received", "receive text messages", AbilityId.MESSAGES),
                Triple("call.state", "phone state", AbilityId.MESSAGES),
                Triple("power.connected", "always", null),
                Triple("power.disconnected", "always", null),
                Triple("battery.low", "always", null),
                Triple("battery.okay", "always", null),
                Triple("screen.on", "always", null),
                Triple("screen.off", "always", null),
                Triple("unlocked", "always", null),
                Triple("network.connected", "always", null),
                Triple("network.lost", "always", null),
                Triple("bluetooth.connected", "nearby devices", null),
                Triple("bluetooth.disconnected", "nearby devices", null),
                Triple("app.foreground", "accessibility", AbilityId.SCREEN),
                Triple("geofence.enter", "location all the time", AbilityId.LOCATION),
                Triple("geofence.exit", "location all the time", AbilityId.LOCATION),
                Triple("location", "location all the time (with 'receptor loc track')", AbilityId.LOCATION),
                Triple("boot", "always", null),
            ),
            EventKind.entries.map { Triple(it.type, it.needs, it.ability) },
        )
    }

    @Test fun `an event is recorded only while the switch for its owning ability is on`() {
        val onlyNotifications: (AbilityId) -> Boolean = { it == AbilityId.NOTIFICATIONS }
        assertEquals(
            setOf("notification.posted", "notification.removed") + EventKind.entries.filter { it.ability == null }.map { it.type },
            EventKind.entries.filter { it.isRecordable(onlyNotifications) }.map { it.type }.toSet(),
        )
        assertFalse(EventKind.SMS_RECEIVED.isRecordable { false })
        assertTrue(EventKind.SMS_RECEIVED.isRecordable { it == AbilityId.MESSAGES })
        assertTrue(EventKind.BOOT.isRecordable { false })
    }

    @Test fun `an event is readable only while its owning ability is on`() {
        assertFalse(EventKind.isReadableWith("notification.posted", emptySet()))
        assertTrue(EventKind.isReadableWith("notification.posted", setOf(AbilityId.NOTIFICATIONS)))
        assertFalse(EventKind.isReadableWith("sms.received", setOf(AbilityId.NOTIFICATIONS)))
        assertFalse(EventKind.isReadableWith("call.state", setOf(AbilityId.NOTIFICATIONS)))
        assertFalse(EventKind.isReadableWith("app.foreground", setOf(AbilityId.USAGE)))
        assertFalse(EventKind.LOCATION.isReadableWith(setOf(AbilityId.SCREEN)))
        assertTrue(EventKind.GEOFENCE_EXIT.isReadableWith(setOf(AbilityId.LOCATION)))
        assertTrue(EventKind.isReadableWith("power.connected", emptySet()))
        assertTrue(EventKind.isReadableWith("boot", emptySet()))
    }

    @Test fun `an event type the registry does not know is never readable`() {
        assertFalse(EventKind.isReadableWith("nfc.tap", AbilityId.entries.toSet()))
    }

    @Test fun `a type pattern names an ability only when every event it matches belongs to that ability`() {
        assertEquals(AbilityId.NOTIFICATIONS, EventKind.findOwningAbility("notification"))
        assertEquals(AbilityId.NOTIFICATIONS, EventKind.findOwningAbility("notification.posted"))
        assertEquals(AbilityId.MESSAGES, EventKind.findOwningAbility("sms.received"))
        assertEquals(AbilityId.MESSAGES, EventKind.findOwningAbility("call*"))
        assertEquals(AbilityId.LOCATION, EventKind.findOwningAbility("geofence"))
        assertEquals(AbilityId.LOCATION, EventKind.findOwningAbility("location"))
        assertEquals(AbilityId.SCREEN, EventKind.findOwningAbility("app.foreground"))
        assertNull(EventKind.findOwningAbility("power"))
        assertNull(EventKind.findOwningAbility("*"))
        assertNull(EventKind.findOwningAbility("cron:0 8 * * *"))
        assertNull(EventKind.findOwningAbility("nfc"))
    }

    @Test fun `a query leaves out the abilities that are off among the events it could match, in ability order`() {
        val on = setOf(AbilityId.NOTIFICATIONS, AbilityId.SCREEN)
        assertEquals(listOf(AbilityId.LOCATION, AbilityId.MESSAGES), EventKind.listLeftOut(null, on))
        assertEquals(listOf(AbilityId.LOCATION, AbilityId.MESSAGES), EventKind.listLeftOut("*", on))
        assertEquals(emptyList(), EventKind.listLeftOut("power", on))
        assertEquals(emptyList(), EventKind.listLeftOut("notification", on))
        assertEquals(emptyList(), EventKind.listLeftOut(null, AbilityId.entries.toSet()))
    }
}
