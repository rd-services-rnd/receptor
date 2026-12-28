package app.receptor.broker.phone

import app.receptor.broker.modules.ModuleClient
import kotlinx.coroutines.Deferred
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.events.EventKind
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsRequest
import receptor.core.policy.RecentCodes
import receptor.core.policy.Redact
import java.time.Instant

internal object TextsJournal {
    suspend fun watch(client: ModuleClient, recentCodes: RecentCodes, record: (EventKind, JsonObject, Boolean) -> Unit): Deferred<Unit> =
        client.call(TextsCall.WATCH, TextsRequest.Empty) { event ->
            recentCodes.see(event.body)
            record(EventKind.SMS_RECEIVED, buildJsonObject {
                put("from", event.from)
                put("text", Redact.codes(event.body).orEmpty())
                put("sent", Instant.ofEpochMilli(event.receivedMs).toString())
            }, true)
        }.connectionEnded
}
