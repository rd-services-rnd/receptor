package receptor.core.audit

import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.wire.BrokerRequest
import kotlin.test.Test
import kotlin.test.assertEquals

class RuntimeReportActorTest {
    private val grants = mapOf("g-acting" to "c-acting")
    private val links = mapOf("link-1" to "c-linked")

    private fun actor(method: String, params: String): String {
        val request = BrokerRequest.parse(method, ReceptorJson.parseToJsonElement(params).jsonObject)
        return RuntimeReportActor.resolveActor(request, grants::get, links::get)
    }

    @Test fun anAuditReportCannotNameItsOwnActor() {
        assertEquals("runtime", actor("audit.record", """{"actor":"c-acting","action":"exec","detail":"{}","outcome":"started"}"""))
    }

    @Test fun anAuditReportIsAttributedToTheConnectionOfItsGrant() {
        assertEquals("c-acting", actor("audit.record", """{"grant":"g-acting","action":"exec","detail":"{}","outcome":"started"}"""))
    }

    @Test fun anAuditReportWithAnUnknownGrantIsUnattributed() {
        assertEquals("runtime", actor("audit.record", """{"grant":"g-forged","actor":"c-acting","action":"exec"}"""))
    }

    @Test fun aTriggerResultCannotProvideItsActor() {
        assertEquals("runtime", actor("trigger.result", """{"connection":"c-acting","run_id":"run","outcome":"ok"}"""))
    }

    @Test fun anUploadIsAttributedToItsLinkOrUnattributedWhenTheLinkIsGone() {
        assertEquals("c-linked", actor("files.uploaded", """{"token":"link-1","path":"~/inbox/a.txt","bytes":"3"}"""))
        assertEquals("runtime", actor("files.uploaded", """{"token":"revoked","path":"~/inbox/a.txt","bytes":"3"}"""))
    }
}
