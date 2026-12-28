package receptor.server.update

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import receptor.core.FailureRecorder
import receptor.core.update.UpdateFeedResult
import receptor.server.hosted.HostedLink

class UpdateFeedClient(
    private val link: HostedLink,
    private val recordFailure: FailureRecorder,
) {
    suspend fun findLatest(): UpdateFeedResult {
        val e = link.findEnrolment() ?: return UpdateFeedResult.Failed.also { recordFailure("Update feed asked before enrolment") }
        return try {
            val res = link.client.get(link.base + UpdateFeedResult.LATEST_PATH) {
                header(HttpHeaders.Authorization, link.bearer(e))
            }
            UpdateFeedResult.parseReply(res.status.value, res.bodyAsText(), recordFailure)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            recordFailure("Update feed request failed")
            UpdateFeedResult.Failed
        }
    }
}
