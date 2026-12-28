package receptor.server.update

import receptor.core.gateway.HostedEnrolment
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import receptor.core.update.UpdateFeedResult
import receptor.server.hosted.HostedEnrolPass
import receptor.server.hosted.HostedLink
import receptor.server.hosted.MemoryHostedStore
import receptor.server.hosted.buildTestGatewayLink
import receptor.server.hosted.grantedSignInForTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class UpdateFeedClientTest {
    private val relay = "http://localhost"
    private val enrolment = HostedEnrolment(relay, "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
    private val bearer = "Bearer 0123456789ab.${"a".repeat(64)}"
    private val feed = """{"version":"0.3.61","build":61,"commit":"${"a".repeat(40)}","date":"2026-11-23","notes":["Updates install on the phone"],"size":3,"sha256":"${"c".repeat(64)}","runtime":{"size":3,"sha256":"${"e".repeat(64)}"},"sandboxes":{}}"""

    private val home: File = Files.createTempDirectory("receptor-update-feed").toFile()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val failures = mutableListOf<String>()
    private val authorizations = mutableListOf<String?>()

    @AfterTest fun deleteHome() {
        home.deleteRecursively()
    }

    private fun ApplicationTestBuilder.relayServing(status: HttpStatusCode, body: String) {
        routing {
            get("/v1/updates/latest") {
                authorizations += call.request.headers["Authorization"]
                assertEquals(emptySet<String>(), call.request.queryParameters.names())
                call.respondText(body, ContentType.Application.Json, status)
            }
        }
    }

    private fun ApplicationTestBuilder.feedClient(enrolled: HostedEnrolment? = enrolment): UpdateFeedClient {
        val link = HostedLink(relay, HostedEnrolPass.SignIn(grantedSignInForTest), MemoryHostedStore(enrolled), buildTestGatewayLink(home, scope), scope, recordFailure = { failures += it }, client = createClient {})
        return UpdateFeedClient(link, failures::add)
    }

    @Test fun `the feed the relay serves is found with the phone's bearer`() = testApplication {
        relayServing(HttpStatusCode.OK, feed)
        val result = feedClient().findLatest()
        assertEquals(61L, (result as UpdateFeedResult.Found).entry.build)
        assertEquals(listOf<String?>(bearer), authorizations)
        assertEquals(emptyList(), failures)
    }

    @Test fun `the relay's refusals and a malformed feed are told apart`() = testApplication {
        relayServing(HttpStatusCode.NotFound, """{"error":"no_feed"}""")
        assertEquals(UpdateFeedResult.NoFeed, feedClient().findLatest())
    }

    @Test fun `a refused phone is told it was refused`() = testApplication {
        relayServing(HttpStatusCode.Unauthorized, "Unknown phone")
        assertEquals(UpdateFeedResult.Refused, feedClient().findLatest())
    }

    @Test fun `a malformed feed is a failure with a log line`() = testApplication {
        relayServing(HttpStatusCode.OK, feed.replace("\"build\":61", "\"build\":\"61\""))
        assertEquals(UpdateFeedResult.Failed, feedClient().findLatest())
        assertEquals(listOf("Update feed entry parsing failed"), failures)
    }

    @Test fun `without an enrolment nothing is asked`() = testApplication {
        relayServing(HttpStatusCode.OK, feed)
        assertEquals(UpdateFeedResult.Failed, feedClient(enrolled = null).findLatest())
        assertEquals(emptyList(), authorizations)
    }
}
