package receptor.core.protocol

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import receptor.core.ReceptorJson
import receptor.core.events.EventKind
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.modules.places.PlacesCall
import receptor.core.modules.places.PlacesEvent
import receptor.core.modules.places.PlacesFence
import receptor.core.modules.places.PlacesRequest
import receptor.core.modules.places.PlacesUpdate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse

class ProtocolPlacesTest {
    private val file = ProtocolFiles.getObject("modules.json")
    private val spec = file.getValue("interfaces").jsonObject.getValue(PlacesCall.targetInterface.version.key).jsonObject
    private val fence = PlacesFence(2, -30.75, 150.5, 100.0)
    private val args = PlacesRequest(listOf(fence), null)
    private val fix = PlacesEvent.Fix(-30.0, 151.0, 42, "fused", 2.5f, null, null, null)

    @Test fun watchAndUpdateMatchTheContract() {
        val watch = spec.getValue("calls").jsonObject.getValue("watch").jsonObject
        assertEquals(PlacesCall.code, watch.getValue("code").jsonPrimitive.int)
        assertEquals(PlacesCall.tier.key, watch.getValue("tier").jsonPrimitive.content)
        val json = PlacesCall.encodeRequest(args)
        assertEquals(watch.getValue("request").jsonObject.keys, ReceptorJson.parseToJsonElement(json).jsonObject.keys)
        assertEquals(args, PlacesCall.parseRequest(json))
        assertEquals("{}", PlacesCall.encodeReply())
        val event = file.getValue("callback").jsonObject.getValue("events").jsonObject.getValue("places_update").jsonObject
        assertEquals(PlacesCall.callback.code, event.getValue("code").jsonPrimitive.int)
        for (update in listOf(PlacesUpdate(null, fix), PlacesUpdate(PlacesEvent.Crossing(2, false), null))) {
            val encoded = PlacesCall.callback.encode(update)
            assertEquals(event.getValue("fields").jsonObject.keys, ReceptorJson.parseToJsonElement(encoded).jsonObject.keys)
            assertEquals(update, PlacesCall.callback.parse(encoded))
        }
    }

    @Test fun invalidWatchesAndUnrequestedFixesAreRejected() {
        val json = PlacesCall.encodeRequest(args)
        for (bad in listOf("91", "1e999", "\"2\"", "null")) {
            assertFails { PlacesCall.parseRequest(json.replace("-30.75", bad)) }
        }
        assertFails { PlacesCall.parseRequest(json.replace("null", "59999")) }
        assertFails { PlacesRequest(listOf(fence, fence), null) }
        assertFails { PlacesCall.callback.parse("""{"crossing":null,"fix":null}""") }
        assertFails { PlacesUpdate(PlacesEvent.Crossing(2, false), fix) }
        assertFalse(args.accepts(fix))
        assertFalse(PlacesRequest(emptyList(), null).isWatching)
    }

    @Test fun onlyPlacesAddsTheThreeLocationEvents() {
        assertEquals(listOf(EventKind.GEOFENCE_ENTER, EventKind.GEOFENCE_EXIT, EventKind.LOCATION),
            Features(setOf(Feature.PLACES)).listEventKinds() - Features.BASE.listEventKinds().toSet())
    }
}
