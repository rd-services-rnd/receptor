package app.receptor.broker

import app.receptor.broker.phone.FilesFetch
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import receptor.core.Exit
import receptor.core.audit.ExecAuditDetail
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.Io
import receptor.core.cli.Tier
import receptor.core.files.DeviceTransfer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesFetchTest {
    private val origin = "https://relay.example"
    private val link = origin + DeviceTransfer.PATH + "l".repeat(64)
    private val caller = Caller("connection", "Test", "grant")
    private val events = mutableListOf<String>()
    private val home = "/home/agent"
    private val io = object : Io by PathIo(emptyMap(), home, home) {
        override suspend fun writeNewFile(path: String, input: InputStream) {
            events += path + " " + input.readBytes().decodeToString()
        }
    }
    private val registry = CommandRegistry({}, Gate { call ->
        assertEquals(Tier.READ, call.command.tierFor(call))
        null
    }).apply {
        add(FilesFetch(
            { origin },
            { _, path -> path.startsWith("$home/") },
            { DeviceTransfer.Proof.find("p".repeat(64)) },
            { url, _, save ->
                assertEquals(link, url.url)
                events += "fetch"
                save(requireNotNull(DeviceTransfer.FileInfo.find("work", "my%20file")), "bytes".byteInputStream())
            },
            { events += "mark $it" },
            { id, device, outcome -> events += "$id $device $outcome" },
        ))
    }

    private fun fetch(vararg args: String) = runBlocking { registry.dispatch(listOf("files", "fetch") + args, caller, io) }

    @Test fun readsMarkTheSessionBeforeSavingAndAuditTheSource() {
        assertEquals(Exit.OK, fetch(link))
        assertEquals(listOf("fetch", "mark connection", "$home/inbox/my file bytes", "connection work ok"), events)
        events.clear()
        assertEquals(Exit.OK, fetch(link, "--to", "documents"))
        assertEquals("$home/documents/my file bytes", events[2])
        assertEquals("receptor files fetch", ExecAuditDetail.forActivityFromCommandLine("receptor files fetch $link"))
    }

    @Test fun invalidLinksAndDestinationsNeverReachTheNetwork() {
        for (raw in listOf(link.replace("relay.", "other."), link + "?more", link + "/../file", link.replace("https", "http"))) {
            assertTrue(fetch(raw) != Exit.OK)
        }
        assertTrue(fetch(link, "--to", "../elsewhere") != Exit.OK)
        assertTrue(events.isEmpty())
        assertEquals(listOf("sqliterc", "jq"), listOf(".sqliterc", "%2E.jq").map { DeviceTransfer.FileInfo.find("work", it)?.name })
        for (name in listOf("..", "a%2fb", "%2E%2E", "%00", "%5C", "%ZZ")) assertNull(DeviceTransfer.FileInfo.find("work", name))
    }
}
