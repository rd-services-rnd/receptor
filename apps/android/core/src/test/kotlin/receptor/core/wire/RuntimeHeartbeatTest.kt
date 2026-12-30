package receptor.core.wire

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.expected.ExpectedText
import receptor.core.gateway.GatewayRoute

class RuntimeHeartbeatTest {
    @Test fun reportDecisionsKeepDefaultsPrimitiveCoercionsAndTrafficValues() {
        val keys = listOf(
            "running", "error", "tailnet_ip", "tailnet_name",
            "hosted_state", "hosted_url", "hosted_error", "shell", "bundled", "battery_unrestricted", "media", "audio", "all_files",
            "tailnet_url", "traffic_tailnet", "traffic_local", "traffic_extra", "future",
        )
        val values = listOf("null", "true", "false", "1", "-1", "1.5", "\"\"", "\"TRUE\"", "\"true\"", "\"1000\"", "\" a  b \"", "[]", "{}")
        val inputs = listOf("{}", """{"traffic_tailnet":"1e3","traffic_extra":17,"future":{"x":true}}""") +
            values.map { v -> keys.joinToString(",", "{", "}") { "\"$it\":$v" } }
        val output = inputs.joinToString("\n\n", postfix = "\n") { "$it\n${snapshot(ReceptorJson.parseToJsonElement(it).jsonObject)}" }
        ExpectedText.requireMatch(this, "runtime-heartbeats.txt", output)
    }

    @Test fun `the instance names the Shell service that sent the report and stays out of diagnostics`() {
        val parsed = RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement("""{"instance":"abc234","running":true}""").jsonObject)
        assertEquals("abc234", parsed.instance)
        assertEquals(listOf("running"), parsed.diagnostics.filter { it.isVisible }.map { it.key })
    }

    @Test fun `a report that names no instance has none`() {
        assertNull(RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement("""{"running":true}""").jsonObject).instance)
        assertNull(RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement("""{"instance":""}""").jsonObject).instance)
    }

    @Test fun `collected sign-ins are read, and a relay that never reports them is told apart from none yet`() {
        val ref = "a".repeat(32)
        fun read(json: String) = RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement(json).jsonObject)
        assertEquals(setOf(ref), read("""{"connection_ready":["$ref"]}""").ready?.map { it.value }?.toSet())
        assertEquals(emptySet(), read("""{"connection_ready":[]}""").ready)
        assertNull(read("{}").ready)
        assertEquals(emptyList(), read("""{"connection_ready":["$ref"]}""").diagnostics.filter { it.isVisible })
    }

    @Test fun `an instance that is not a short id is dropped`() {
        for (bad in listOf("\"Shell said so\"", "\"${"a".repeat(33)}\"", "\"ab-cd\"", "{}")) {
            assertNull(RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement("""{"instance":$bad}""").jsonObject).instance, bad)
        }
    }

    private fun snapshot(report: JsonObject): List<Any?> {
        val parsed = RuntimeHeartbeat.parse(report)
        val status = listOf(
            parsed.isRunning, parsed.error, parsed.tailnetIp, parsed.tailnetName,
            parsed.hostedState, parsed.hostedUrl, parsed.hostedError,
            parsed.tailnetBase,
        )
        val diagnostics = parsed.diagnostics.filter { it.isVisible }.map { listOf(it.key, it.value, it.trafficAtMs) }
        return status + listOf(parsed.trafficAtMs.mapKeys { it.key.key }, diagnostics)
    }

    @Test fun `the gateway routing prefix the Shell reports is read, and stays out of diagnostics`() {
        val prefix = "0123456789ab.${"c".repeat(32)}."
        val parsed = RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement("""{"running":true,"hosted_route":"$prefix"}""").jsonObject)
        assertEquals(GatewayRoute.parse(prefix), parsed.hostedRoute)
        assertEquals(listOf("running"), parsed.diagnostics.filter { it.isVisible }.map { it.key })
    }

    @Test fun `the account the relay names is read, and stays out of what agents see`() {
        val parsed = RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement("""{"running":true,"hosted_account":"owner@example.com"}""").jsonObject)
        assertEquals("owner@example.com", parsed.hostedAccount?.value)
        assertFalse(parsed.listStatusDiagnostics().any { it.key == RuntimeHeartbeat.HOSTED_ACCOUNT_KEY })
        assertNull(RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement("""{"hosted_account":"owner"}""").jsonObject).hostedAccount)
    }

    @Test fun `a report with no routing prefix, or one that is not a prefix, has none`() {
        for (report in listOf("{}", """{"hosted_route":""}""", """{"hosted_route":"../evil"}""", """{"hosted_route":7}""", """{"hosted_route":{}}""")) {
            assertNull(RuntimeHeartbeat.parse(ReceptorJson.parseToJsonElement(report).jsonObject).hostedRoute, report)
        }
    }

    private val hostingReport = ReceptorJson.parseToJsonElement(
        """{"instance":"abc","version":"0.3.1577","up":"0m","hosted_url":"https://mcp.example.test/mcp","hosted_route":"/p/x",""" +
            """"hosted_state":"asleep","hosted_error":"x","hosted_give_up_at":"1","hosted_give_up_result":"done",""" +
            """"server":"http://127.0.0.1:8977/mcp","running":true,"error":"x","tailnet_url":"http://t","tailnet_ip":"100.64.0.1",""" +
            """"tailnet_name":"phone","traffic_local":5,"standby_bucket":10,"version_code":1577,"battery_unrestricted":false,""" +
            """"can_install":false,"last_exit":"none recorded"}""",
    ).jsonObject

    @Test fun `status leaves out the hosting fields`() {
        val keys = RuntimeHeartbeat.parse(hostingReport).listStatusDiagnostics().map { it.key }

        assertEquals(listOf("version", "up", "standby_bucket", "version_code", "battery_unrestricted", "can_install", "last_exit"), keys)
    }
}
