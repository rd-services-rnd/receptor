package receptor.core.protocol

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.files.FrontHome
import receptor.core.wire.FileReply
import receptor.core.wire.FrontHomesReply
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class ProtocolFrontHomesTest {
    private val file = ProtocolFiles.getObject("front-homes.json")
    private val home = FrontHome.parse("first")

    private fun key(section: String, key: String) = file.getValue(section).jsonObject.getValue(key).jsonPrimitive.content

    @Test fun theHeartbeatListsTheConnectionsThatAreStillLive() {
        assertEquals(key("heartbeat", "connections"), FrontHomesReply.CONNECTIONS)
        val reply = buildJsonObject { put(FrontHomesReply.CONNECTIONS, FrontHomesReply.build(listOf(home.connectionId))) }
        assertEquals(setOf(home), FrontHomesReply.parse(reply))
        assertNull(FrontHomesReply.parse(buildJsonObject {}))
    }

    @Test fun theFileRepliesNameTheConnectionThatOwnsTheFrontPath() {
        val field = key("fileReply", "connection")
        val share = FileReply.buildShare("/file", null, home)
        val upload = FileReply.buildUpload("/inbox", 12, null, home)
        assertEquals(home.connectionId, share.getValue(field).jsonPrimitive.content)
        assertEquals(home.connectionId, upload.getValue(field).jsonPrimitive.content)
        assertEquals(home, assertIs<FileReply.Available<FileReply.Share>>(FileReply.parseShare(share)).file.frontHome)
        assertEquals(home, assertIs<FileReply.Available<FileReply.Upload>>(FileReply.parseUpload(upload) {}).file.frontHome)
        assertFailsWith<IllegalArgumentException> { FrontHome.parse("../other") }
    }
}
