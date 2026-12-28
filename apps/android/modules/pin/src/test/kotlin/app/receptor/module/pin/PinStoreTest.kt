package app.receptor.module.pin

import app.receptor.uikit.apps.AppChoice
import android.content.SharedPreferences
import java.lang.reflect.Proxy
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinLimits
import receptor.core.modules.pin.PinRefusal
import receptor.core.modules.pin.PinReply
import receptor.core.modules.pin.PinTarget
import receptor.core.screen.SavedPin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PinStoreTest {
    @Test fun listingGivesEachSavedTargetAndItsAskSettingInOrderAndNoDigits() {
        val fixture = Fixture()
        fixture.store.save("example.b", "B", false, assertNotNull(SavedPin.find("5002")))
        fixture.store.save("example.a", "A", true, assertNotNull(SavedPin.find("5001")))
        fixture.store.save(PinTarget.LOCK_SCREEN, "Lock screen", true, assertNotNull(SavedPin.find("5003")))

        val result = fixture.list()
        assertEquals(ModuleProtocol.ACCEPTED, result.status)
        assertEquals("""{"pins":[{"target":"example.a","ask":true},{"target":"example.b","ask":false},{"target":"lock_screen","ask":false}]}""", result.json)
        assertFalse(listOf("5001", "5002", "5003").any { result.json.contains(it) })
        assertTrue(fixture.failures.isEmpty())
    }

    @Test fun argumentsItCannotReadAreRefusedWithoutReachingTheStore() {
        val fixture = Fixture()

        val result = runPinModuleCall(PinCall.FORGET_PIN, { """{"target":"_bad"}""" }, { error("The store was reached") }, fixture.failures::add)
        assertEquals(ModuleProtocol.REFUSED, result.status)
        assertEquals(PinRefusal.INVALID.encode(), result.json)
        assertEquals(listOf("Invalid PIN module arguments"), fixture.failures)
    }

    @Test fun listingAnEmptyStoreGivesAnEmptyList() {
        assertEquals("""{"pins":[]}""", Fixture().list().json)
    }

    @Test fun listingSkipsARecordItCannotReadAndLogsIt() {
        val fixture = Fixture()
        fixture.store.save("example.a", "A", true, assertNotNull(SavedPin.find("5001")))
        fixture.values["example.broken"] = "not a record"

        assertEquals("""{"pins":[{"target":"example.a","ask":true}]}""", fixture.list().json)
        assertEquals(listOf("Could not read saved PIN metadata"), fixture.failures)
    }

    @Test fun listingAStoreAlreadyPastTheLimitRefusesInsteadOfCuttingTheList() {
        val fixture = Fixture()
        fixture.fillWith(PinLimits.MAX_SAVED_PINS + 1)

        val result = fixture.list()
        assertEquals(ModuleProtocol.REFUSED, result.status)
        assertEquals(PinRefusal.FAILED.encode(), result.json)
    }

    @Test fun aFullStoreHasRoomOnlyForTargetsItAlreadyHolds() {
        val fixture = Fixture()
        fixture.fillWith(PinLimits.MAX_SAVED_PINS - 1)
        assertTrue(fixture.store.hasRoomFor(PinTarget.LOCK_SCREEN))
        fixture.store.save(PinTarget.LOCK_SCREEN, "Lock screen", true, assertNotNull(SavedPin.find("5001")))

        assertFalse(fixture.store.hasRoomFor("example.new"))
        assertTrue(fixture.store.hasRoomFor("example.app0"))
        assertTrue(fixture.store.hasRoomFor(PinTarget.LOCK_SCREEN))
    }

    @Test fun savingANewTargetInAFullStoreFailsAndReplacingASavedOneWorks() {
        val fixture = Fixture()
        fixture.fillWith(PinLimits.MAX_SAVED_PINS)

        assertFailsWith<IllegalStateException> { fixture.store.save("example.new", "New", true, assertNotNull(SavedPin.find("5002"))) }
        assertNull(fixture.store.find("example.new"))
        fixture.store.save("example.app0", "Renamed", true, assertNotNull(SavedPin.find("5002")))
        assertEquals("Renamed", assertNotNull(fixture.store.find("example.app0")).label)
    }

    @Test fun aSavedAMissingAndAnUnreadablePinAreToldApart() {
        val fixture = Fixture()
        fixture.store.save("example.saved", "Saved", true, assertNotNull(SavedPin.find("5001")))
        fixture.values["example.broken"] = "not a record"

        assertEquals("Saved", (fixture.store.getState("example.saved") as SavedPinState.Saved).record.label)
        assertEquals(SavedPinState.None, fixture.store.getState("example.missing"))
        assertEquals(SavedPinState.Unreadable, fixture.store.getState("example.broken"))
        assertEquals(listOf("Could not read saved PIN metadata"), fixture.failures)
    }

    @Test fun thePageListsEverySavedAppByNameAndOffersOnlyTheOthers() {
        val fixture = Fixture()
        fixture.store.save("example.pay", "Pay", true, assertNotNull(SavedPin.find("5001")))
        fixture.values["example.broken"] = "not a record"
        val installed = listOf(AppChoice("example.mail", "Mail"), AppChoice("example.pay", "Alpha Pay"))

        val list = PinList.read(fixture.store, installed)
        assertEquals(listOf("Alpha Pay", "example.broken"), list.apps.map { it.name })
        assertEquals(SavedPinState.Unreadable, list.apps.last().state)
        assertEquals(listOf(AppChoice("example.mail", "Mail")), list.otherApps)
        assertEquals(SavedPinState.None, list.lockScreen)
        assertTrue(list.hasRoom)
    }

    private class Fixture {
        fun fillWith(count: Int) = repeat(count) { values["example.app$it"] = """{"label":"App","sealed":"sealed","ask":true}""" }

        val values = mutableMapOf<String, String>()
        val failures = mutableListOf<String>()
        val sealedPins = mutableMapOf<String, MutableList<String>>()
        private val preferences = fake(SharedPreferences::class.java) { _, method, args ->
            when (method) {
                "getString" -> values[args[0]] ?: args[1]
                "getAll" -> values.toMap()
                "edit" -> editor()
                else -> error(method)
            }
        }
        val store = PinStore(preferences, seal = { target, pin ->
            sealedPins.getOrPut(target, ::mutableListOf).add(pin.revealDigitsToSealOrType())
            "sealed"
        }, unseal = { target, _ ->
            assertNotNull(SavedPin.find(sealedPins.getValue(target).last()))
        }, recordFailure = failures::add)

        fun list(): PinModuleReply = runPinModuleCall(PinCall.LIST_PINS, { "{}" }, { PinReply.Listed(store.list()) }, failures::add)

        private fun editor(): SharedPreferences.Editor {
            val staged = mutableMapOf<String, String>()
            return fake(SharedPreferences.Editor::class.java) { editor, method, args ->
                when (method) {
                    "putString" -> {
                        staged[args[0] as String] = args[1] as String
                        editor
                    }
                    "commit" -> {
                        values.putAll(staged)
                        true
                    }
                    else -> error(method)
                }
            }
        }

        private fun <T : Any> fake(type: Class<T>, handle: (Any, String, Array<out Any?>) -> Any?): T =
            checkNotNull(type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                handle(proxy, method.name, args ?: emptyArray())
            }))
    }
}
