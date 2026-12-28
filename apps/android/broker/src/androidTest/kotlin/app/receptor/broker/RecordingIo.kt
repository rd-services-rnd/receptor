package app.receptor.broker

import receptor.core.cli.Io
import receptor.core.files.PathKind
import receptor.core.files.PathKindResult

class RecordingIo(
    private val pathKinds: Map<String, PathKind> = emptyMap(),
    override val home: String = "/data/local/tmp",
) : Io {
    override val clock = receptor.core.Clock { 0 }
    val stdout = StringBuilder()
    val stderr = StringBuilder()
    override val cwd = "/data/local/tmp"
    override suspend fun out(text: String) { stdout.append(text) }
    override suspend fun err(text: String) { stderr.append(text) }
    override suspend fun stdin() = byteArrayOf()
    override suspend fun copyStdin(to: java.io.OutputStream, limit: receptor.core.cli.StdinLimit) = 0L
    override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected file write")
    override suspend fun readPathKind(path: String): PathKindResult = PathKindResult.Answered(pathKinds[path] ?: PathKind.MISSING)
}
