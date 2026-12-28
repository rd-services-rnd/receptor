package receptor.core.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.audit.SignInRefusal
import receptor.core.auth.AuthorizeReply
import receptor.core.gateway.ApprovalReply
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProtocolApprovalReplyTest {
    private val approval = ProtocolFiles.getObject("device-sets.json").getValue("approval").jsonObject
    private val json = approval.getValue("json").jsonObject
    private val statusField = json.getValue("statusField").jsonPrimitive.content

    private val replies = listOf(
        AuthorizeReply("pending", pendingId = "p1", clientName = "Claude", matchNumber = "42"),
        AuthorizeReply("pending", pendingId = "p1"),
        AuthorizeReply("redirect", redirect = "https://claude.ai/cb?code=c"),
        AuthorizeReply("error", message = "No", refusal = "paused"),
        AuthorizeReply("error", message = "No"),
    )

    private fun listFields(section: String, status: String): Set<String> =
        json.getValue(section).jsonObject[status]?.let(ProtocolRelay::listTexts).orEmpty().toSet()

    private fun toFields(body: JsonObject): Pair<String, Set<String>> =
        body.getValue(statusField).jsonPrimitive.content to body.keys - statusField

    @Test fun theStatusesAreExactlyThoseInTheProtocolFile() {
        assertEquals(ProtocolRelay.listTexts(json.getValue("statuses")), ApprovalReply.Status.entries.map { it.wireName })
    }

    @Test fun eachStatusCarriesItsFieldsAndOnlyItsOptionalOnesBesides() {
        val seen = replies.map { toFields(ApprovalReply.build(it).toJson()) }
        for (status in ProtocolRelay.listTexts(json.getValue("statuses"))) {
            val bodies = seen.filter { it.first == status }.map { it.second }
            val required = listFields("fields", status)
            assertEquals(required, bodies.reduce(Set<String>::intersect), status)
            assertEquals(required + listFields("optionalFields", status), bodies.reduce(Set<String>::union), status)
        }
    }

    @Test fun everyReasonThePhoneGivesIsInTheProtocolFile() {
        val reasons = ProtocolRelay.listTexts(approval.getValue("reasons"))
        assertEquals(emptyList(), SignInRefusal.Authorization.entries.map { it.wire } - reasons.toSet())
    }

    @Test fun theBodyIsAskedForOnlyByNamingItsMediaType() {
        val accept = json.getValue("accept").jsonPrimitive.content
        for (value in listOf(accept, "text/html, $accept;q=0.9", accept.uppercase())) assertTrue(ApprovalReply.isNamedIn(value), value)
        for (value in listOf(null, "", "*/*", "application/*", "$accept-seq", "text/html")) assertFalse(ApprovalReply.isNamedIn(value), value)
    }
}
