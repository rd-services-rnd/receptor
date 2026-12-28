package receptor.server.http

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import receptor.core.audit.ActivityPage
import receptor.core.connection.ConnectionHealthPage
import receptor.core.connection.ListenPort
import receptor.core.gateway.HostedEnrolment
import receptor.core.http.TailnetNameMemory
import receptor.core.remote.NarrowResult
import receptor.core.testIds
import receptor.server.broker.BrokerCalls
import receptor.server.broker.BrokerTransport
import receptor.server.direct.HostStatus
import receptor.server.egress.EgressPolicyClient
import receptor.server.egress.EgressTracker
import receptor.server.files.JvmImageCodec
import receptor.server.hosted.GatewayLink
import receptor.server.hosted.GatewayRelayHarness
import receptor.server.hosted.HostedEnrolPass
import receptor.server.hosted.HostedLink
import receptor.server.hosted.MemoryHostedStore
import receptor.server.mcp.Busy
import receptor.server.mcp.ReceptorProcessRunner
import receptor.shell.FrontHomes
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TakenPortTest : EndToEndFixture() {
    private val otherApp = ServerSocket(0, 1, InetAddress.getByName(LocalHttpServer.LOOPBACK))
    private val port = otherApp.localPort
    private val status = MutableStateFlow(HostStatus())
    private val transport = BrokerTransport { _, _, _ -> JsonObject(emptyMap()) }
    private val server = LocalHttpServer(
        LocalHttpServerConfig(
            createRunner = { ReceptorProcessRunner() },
            transport = transport,
            brokerCalls = BrokerCalls(transport, inputFailures::add),
            images = JvmImageCodec,
            scope = jobScope,
            busy = Busy.None,
            frontHomes = FrontHomes(home),
            ids = testIds(),
            sandboxes = sandboxes,
            egress = EgressTracker(EgressPolicyClient.Closed, inputFailures::add),
            versionName = "test",
            tailnetNameMemory = TailnetNameMemory({ null }, {}),
            onTraffic = {},
            uploadStagingDir = home,
            status = status,
            recordFailure = inputFailures::add,
            port = port,
            findTailnet = { null },
        ),
    )

    @AfterTest fun close() {
        server.stop()
        otherApp.close()
    }

    @Test fun `Receptor runs without showing an address it doesn't hold, then takes the port back`() {
        server.start()
        assertEquals(HostStatus(running = true, takenPorts = setOf(ListenPort.THIS_PHONE)), status.value)
        repeat(2) { server.updatePorts() }
        assertEquals(listOf(LocalPorts.PRIVATE_PORT_TAKEN), inputFailures)
        otherApp.close()
        server.updatePorts()
        assertEquals(HostStatus(running = true, addresses = listOf("http://127.0.0.1:$port/mcp")), status.value)
    }

    @Test fun `the Receptor address answers while another app holds the port`() {
        server.start()
        GatewayRelayHarness(home, files = null).runWithPhone({ client ->
            val gateway = GatewayLink(
                requireNotNull(server.httpConfig), "https://mcp.example.test", jobScope, {},
                { ActivityPage(emptyList(), more = false) }, { ConnectionHealthPage(emptyList()) }, { NarrowResult.REFUSED }, inputFailures::add,
            )
            val enrolment = HostedEnrolment("http://localhost", "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
            val link = HostedLink("http://localhost", HostedEnrolPass.None, MemoryHostedStore(enrolment), gateway, jobScope, inputFailures::add, client = client)
            link.start()
            link::stop
        }) {
            assertEquals(401, send("POST", "/mcp", emptyMap(), "{}".toByteArray()).status)
        }
        assertEquals(setOf(ListenPort.THIS_PHONE), status.value.takenPorts)
    }
}
