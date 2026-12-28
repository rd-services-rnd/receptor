package receptor.core.cli

import receptor.core.android.GeofenceInput
import kotlin.test.Test
import kotlin.test.assertEquals

class GeofenceInputTest {
    @Test fun keepsEmptyNamesAndSkipsTheEnteringExtraWhenTheNameIsAbsent() {
        for (name in listOf(null, "", " Place ")) for (entering in listOf(true, false)) {
            var reads = 0
            val actual = parse(name) { reads++; entering }
            assertEquals(name?.let { (if (entering) "geofence.enter" else "geofence.exit") to it }, actual)
            assertEquals(if (name == null) 0 else 1, reads)
        }
    }

    private fun parse(name: String?, entering: () -> Boolean): Pair<String, String>? = when (val input = GeofenceInput.parse(name, entering)) {
        GeofenceInput.Ignore -> null
        is GeofenceInput.Crossing -> input.direction.event.type to input.name
    }
}
