package app.receptor.broker

import app.receptor.broker.phone.ContentUris
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.Io
import receptor.core.cli.StdinLimit
import receptor.core.features.Feature
import receptor.core.features.Features
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.files.PathKindResult

class ContentUrisTest {
    private class RecordingIo : Io {
        val stdout = StringBuilder()
        override val clock = Clock { 0 }
        override val cwd: String? = null
        override val home: String? = null
        override suspend fun out(text: String) { stdout.append(text) }
        override suspend fun err(text: String) = error("Unexpected error")
        override suspend fun stdin() = ByteArray(0)
        override suspend fun copyStdin(to: OutputStream, limit: StdinLimit) = 0L
        override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected file")
        override suspend fun readPathKind(path: String): PathKindResult = error("Unexpected path check")
    }

    private fun listEmittedUris(command: ContentUris): List<String> = runBlocking {
        val io = RecordingIo()
        val registry = CommandRegistry({}, Gate { null }).apply { add(command) }
        assertEquals(Exit.OK, registry.dispatch(command.name.split(' ') + "--json", Caller("c", "Test", ""), io))
        io.stdout.lines().filter { it.isNotBlank() }.map { Json.parseToJsonElement(it).jsonObject.getValue("uri").jsonPrimitive.content }
    }

    @Test
    fun `text messages are listed only while the feature is present`() {
        var features = Features.BASE
        val command = ContentUris { features }
        assertEquals(emptyList(), listEmittedUris(command))
        features = Features(setOf(Feature.TEXT_MESSAGES))
        assertEquals(listOf("content://sms/inbox", "content://sms/sent"), listEmittedUris(command))
    }
}
