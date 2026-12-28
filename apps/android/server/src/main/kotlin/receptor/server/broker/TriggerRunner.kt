package receptor.server.broker

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.events.WebhookDelivery
import receptor.core.mcp.CallEnvironment
import receptor.core.runOrLetRecorderHandleFailure
import receptor.core.net.EgressDecision
import receptor.core.net.SitePattern
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxTrigger
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import receptor.core.wire.TriggerRun
import receptor.server.egress.EgressTracker
import receptor.server.mcp.CallGrantIssuer
import receptor.server.mcp.SandboxExec
import receptor.server.mcp.SandboxJobStart
import receptor.server.mcp.Sandboxes
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import kotlin.coroutines.coroutineContext

class TriggerRunner(
    private val scope: CoroutineScope,
    private val transport: BrokerTransport,
    private val grants: CallGrantIssuer,
    private val egress: EgressTracker,
    private val sandboxes: Sandboxes = Sandboxes.None,
    private val recordFailure: FailureRecorder,
    private val resolve: (host: String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
) {
    private val jobs = SandboxExec(sandboxes, recordFailure = recordFailure)

    suspend fun loop() {
        while (coroutineContext.isActive) {
            val runs = try {
                transport.rpc(BrokerMethod.TRIGGER_NEXT, BrokerRequest.NextTrigger(BrokerRequest.NextTrigger.DEFAULT_TIMEOUT_MS).toWire(), timeoutMs = NEXT_TRIGGER_RPC_TIMEOUT_MS) as? JsonArray
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recordFailure("Trigger polling failed")
                delay(POLL_RETRY_DELAY_MS)
                continue
            } ?: continue
            for (r in runs) scope.launch { recordFailure.runOrLetRecorderHandleFailure("Trigger execution failed") { handle(r.jsonObject) } }
        }
    }

    private suspend fun handle(json: JsonObject) {
        when (val run = TriggerRun.parse(json)) {
            is TriggerRun.Script -> {
                val eventJson = ReceptorJson.encodeToString(JsonObject.serializer(), run.event).take(SandboxTrigger.MAX_EVENT_CHARS)
                val sandboxRun = SandboxRun(
                    cmd = run.command,
                    timeoutMs = run.timeoutS * 1000L,
                    background = true,
                    call = CallEnvironment(run.callGrant, client = "", call = run.id),
                    trigger = SandboxTrigger(run.name, eventJson),
                )
                val tracked = egress.beginBackground(run.slot, run.command, scope, run.id)
                val job = try {
                    jobs.startJob(run.slot, sandboxRun, scope) {
                        scope.launch {
                            tracked.finishAndReport()
                            deleteCallGrant(run.callGrant)
                        }
                    }
                } catch (e: Exception) {
                    tracked.finishAndReport()
                    deleteCallGrant(run.callGrant)
                    throw e
                }
                when (job) {
                    is SandboxJobStart.Started -> report(run, "job ${job.id}", "ok")
                    is SandboxJobStart.NotStarted -> {
                        tracked.finishAndReport()
                        deleteCallGrant(run.callGrant)
                        report(run, if (job.result === SandboxExec.BUSY) "too many commands running" else "its sandbox didn't answer", "error")
                    }
                }
            }
            is TriggerRun.Webhook -> {
                var outcome = "error"
                var detail = ""
                for (attempt in 1..WEBHOOK_ATTEMPTS) {
                    val code = post(run)
                    detail = "HTTP $code"
                    if (code in 200..299) { outcome = "ok"; break }
                    delay(attempt * WEBHOOK_BACKOFF_MS)
                }
                report(run, detail, outcome)
            }
        }
    }

    private suspend fun deleteCallGrant(grant: String) {
        recordFailure.runOrLetRecorderHandleFailure("Run grant ending failed") {
            grants.deleteCallGrant(grant)
        }
    }

    private suspend fun post(run: TriggerRun.Webhook): Int = withContext(Dispatchers.IO) {
        try {
            val url = URL(run.url)
            requireAllowedAddresses(run.allowedSite, resolve(url.host))
            postWebhook(url.openConnection() as HttpURLConnection, run.delivery)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordFailure("Webhook posting failed")
            -1
        }
    }

    private suspend fun report(run: TriggerRun, detail: String, outcome: String) {
        recordFailure.runOrLetRecorderHandleFailure("Trigger result reporting failed") {
            transport.rpc(BrokerMethod.TRIGGER_RESULT, BrokerRequest.TriggerResult(run.id, detail, outcome).toWire())
        }
    }

    companion object {
        internal fun requireAllowedAddresses(allowedSite: SitePattern?, addresses: List<InetAddress>) {
            require(addresses.isNotEmpty() && addresses.all { EgressDecision.isAllowedAddress(allowedSite, it.address) }) { "webhook host has an address it may not use" }
        }

        internal fun postWebhook(c: HttpURLConnection, delivery: WebhookDelivery): Int {
            try {
                c.requestMethod = "POST"
                c.connectTimeout = WEBHOOK_CONNECT_TIMEOUT_MS
                c.readTimeout = WEBHOOK_READ_TIMEOUT_MS
                c.instanceFollowRedirects = false
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("webhook-id", delivery.id)
                c.setRequestProperty("webhook-timestamp", delivery.timestampSeconds.toString())
                c.setRequestProperty("webhook-signature", delivery.signature)
                c.outputStream.use { it.write(delivery.body.toByteArray()) }
                return c.responseCode
            } finally {
                c.disconnect()
            }
        }

        private const val NEXT_TRIGGER_RPC_TIMEOUT_MS = 60_000
        private const val POLL_RETRY_DELAY_MS = 10_000L
        private const val WEBHOOK_ATTEMPTS = 3
        private const val WEBHOOK_BACKOFF_MS = 5_000L
        private const val WEBHOOK_CONNECT_TIMEOUT_MS = 10_000
        private const val WEBHOOK_READ_TIMEOUT_MS = 15_000
    }
}
