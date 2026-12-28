package receptor.core.wire

import kotlinx.serialization.json.JsonNull
import receptor.core.ReceptorJson
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class FileReplyTest {
    private val sandbox = FileReply.Sandbox(SandboxSlot.ONLINE1, "a1")

    @Test fun aSandboxShareNamesTheSlotAndItsAssignment() {
        val reply = FileReply.buildShare("/file", sandbox)
        assertEquals("""{"path":"/file","slot":"online1","assignment":"a1"}""", reply.toString())
        val parsed = assertIs<FileReply.Available<FileReply.Share>>(FileReply.parseShare(reply)).file
        assertEquals("/file", parsed.path)
        assertEquals(sandbox, parsed.sandbox)
    }

    @Test fun aSandboxUploadNamesTheSlotItsAssignmentAndTheByteLimit() {
        val reply = FileReply.buildUpload("/inbox", 12, sandbox)
        assertEquals("""{"dir":"/inbox","maxBytes":12,"slot":"online1","assignment":"a1"}""", reply.toString())
        val parsed = assertIs<FileReply.Available<FileReply.Upload>>(FileReply.parseUpload(reply) {}).file
        assertEquals("/inbox", parsed.dir)
        assertEquals(12L, parsed.maxBytes.getOrThrow())
        assertEquals(sandbox, parsed.sandbox)
    }

    @Test fun aMissingLinkOrMissingAssignmentCannotRouteToASandbox() {
        assertEquals(FileReply.Unavailable, FileReply.parseShare(JsonNull))
        val local = assertIs<FileReply.Available<FileReply.Share>>(FileReply.parseShare(FileReply.buildShare("/file", null)))
        assertNull(local.file.sandbox)
        assertFailsWith<IllegalArgumentException> {
            FileReply.parseShare(ReceptorJson.parseToJsonElement("""{"path":"/file","slot":"online1"}"""))
        }
    }

    @Test fun malformedShareFieldsCannotNameAFileOrRoute() {
        for (json in listOf(
            """{"path":null}""",
            """{"path":12}""",
            """{"path":"/file","front_connection":null}""",
            """{"path":"/file","front_connection":"c1","slot":"online1","assignment":"a1"}""",
            """{"path":"/file","slot":"online1","assignment":12}""",
        )) {
            assertFailsWith<IllegalArgumentException> { FileReply.parseShare(ReceptorJson.parseToJsonElement(json)) }
        }
    }

    @Test fun nonObjectUploadsAreUnavailable() {
        assertEquals(FileReply.Unavailable, FileReply.parseUpload(ReceptorJson.parseToJsonElement("[]")) {})
    }

    @Test fun malformedUploadLimitIsReportedAndCannotBeUsed() {
        val failures = mutableListOf<String>()
        val input = ReceptorJson.parseToJsonElement("""{"dir":"/inbox","maxBytes":null,"front_connection":"c1"}""")
        val upload = assertIs<FileReply.Available<FileReply.Upload>>(FileReply.parseUpload(input, failures::add)).file
        assertEquals("c1", upload.frontHome?.connectionId)
        assertEquals(true, upload.maxBytes.isFailure)
        assertEquals(listOf("Invalid upload size"), failures)
    }
}
