package app.receptor.broker

import receptor.core.Clock
import receptor.core.cli.Io
import receptor.core.cli.StdinLimit
import receptor.core.files.PathKindResult
import java.io.OutputStream

internal class TextsRoutingIo : Io {
    val stdout = StringBuilder()
    val stderr = StringBuilder()
    override val clock = Clock { 0L }
    override val cwd: String? = null
    override val home: String? = null
    override suspend fun out(text: String) { stdout.append(text) }
    override suspend fun err(text: String) { stderr.append(text) }
    override suspend fun stdin(): ByteArray = error("Unexpected input")
    override suspend fun copyStdin(to: OutputStream, limit: StdinLimit): Long = error("Unexpected input")
    override suspend fun readPathKind(path: String): PathKindResult = error("Unexpected file lookup")
    override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected file")
}
