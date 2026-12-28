package receptor.core.cli

import receptor.core.abilities.AbilityId
import receptor.core.prefs.StoredKey.Family
import receptor.core.prefs.StoredSwitch
import receptor.core.prefs.StoredTraffic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class StoredPreferencesTest {
    @Test fun switchesKeepExactStringComparisonsAndPresence() {
        val cases = listOf(null, "", " ", "0", "1", "01", "true", "false", " 1", "1 ", "-1", "+1", "bad", "\n")
        for (stored in cases) {
            val input = StoredSwitch.parse(stored)
            assertEquals(stored == "1", input.isOn)
            assertEquals(stored != "0", input.isNotOff)
        }
    }

    @Test fun anAbilityNeverSwitchedOnReadsAsOffOnAFreshInstallHealthIncluded() {
        val freshInstall = emptyMap<String, String>()
        val isOn = AbilityId.entries.associateWith { StoredSwitch.parse(freshInstall[Family.ABILITY.toKey(it.key).value]).isOn }
        assertEquals(AbilityId.entries.associateWith { false }, isOn)
        assertFalse(isOn.getValue(AbilityId.HEALTH))
    }

    @Test fun trafficKeepsSignedValuesOverflowAndZeroFallback() {
        val cases = listOf(null, "", "bad", " 1", "1 ", "1.0", "+1", "-1", "0", "123", Long.MIN_VALUE.toString(), Long.MAX_VALUE.toString(), "9223372036854775808")
        for (stored in cases) {
            val events = mutableListOf<String>()
            val input = StoredTraffic.parse(stored, events::add)
            assertEquals(stored?.toLongOrNull() ?: 0L, input.toEpochMillis())
            assertEquals(if (stored != null && stored.toLongOrNull() == null) listOf("Invalid stored traffic time") else emptyList(), events)
        }
        assertEquals(StoredTraffic.Missing, StoredTraffic.parse(null) { error(it) })
        assertEquals(StoredTraffic.Invalid, StoredTraffic.parse("bad") {})
    }
}
