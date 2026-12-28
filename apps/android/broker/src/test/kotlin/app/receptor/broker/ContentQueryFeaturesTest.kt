package app.receptor.broker

import app.receptor.broker.phone.ContentQuery
import kotlinx.coroutines.runBlocking
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.Io
import receptor.core.cli.StdinLimit
import receptor.core.files.PathKindResult
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class ContentQueryFeaturesTest {
    private class RecordingIo : Io {
        val stderr = StringBuilder()
        override val clock = Clock { 0 }
        override val cwd: String? = null
        override val home: String? = null
        override suspend fun out(text: String) = error("Unexpected output")
        override suspend fun err(text: String) { stderr.append(text) }
        override suspend fun stdin() = ByteArray(0)
        override suspend fun copyStdin(to: OutputStream, limit: StdinLimit) = 0L
        override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected file")
        override suspend fun readPathKind(path: String): PathKindResult = error("Unexpected path check")
    }

    @Test fun `content descriptions name only the source`() {
        val command = ContentQuery(BrokerApp())
        fun done(path: String): String? {
            val args = Args.parse(listOf("content://$path", "--where=private=123"), command.allOptions())
            val call = Call(command, args, Caller("c", "Test", ""), RecordingIo()) {}
            return command.describe(call)?.done
        }
        assertEquals("Read text messages", done("sms/inbox"))
        assertEquals(null, done("unknown/private"))
    }

    @Test fun `what has a command of its own is refused by name`() = runBlocking {
        val expected = mapOf(
            "content://com.android.contacts/contacts" to "contacts search", "content://0@com.android.calendar/events" to "calendar events",
            "content://media/external/images/media" to "photos search",
        )
        for ((uri, command) in expected) {
            val io = RecordingIo()
            val registry = CommandRegistry({}, Gate { null }).apply { add(ContentQuery(BrokerApp())) }
            assertEquals(Exit.USAGE, registry.dispatch(listOf("content", "query", uri), Caller("c", "Test", ""), io), uri)
            assertContains(io.stderr.toString(), "receptor $command")
        }
    }

    @Test fun `the base app refuses to read text messages as unavailable`() = runBlocking {
        val io = RecordingIo()
        val registry = CommandRegistry({}, Gate { null }).apply { add(ContentQuery(BrokerApp())) }
        val exit = registry.dispatch(listOf("content", "query", "content://sms/inbox"), Caller("c", "Test", ""), io)
        assertEquals(Exit.UNAVAILABLE, exit, io.stderr.toString())
        assertEquals("this version of Receptor doesn't read text messages", io.stderr.toString().lines().first().substringAfter(": "))
    }
}
