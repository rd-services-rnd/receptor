package receptor.core.cli

import receptor.core.Clock
import receptor.core.files.PathKindResult
import java.io.OutputStream

class FakeIo(override val clock: Clock = Clock { 0 }) : Io {
    val out = StringBuilder()
    var beforeReplace: () -> Unit = {}
    val files = mutableMapOf<String, ByteArray>()
    val err = StringBuilder()
    override suspend fun out(text: String) { out.append(text) }
    override suspend fun err(text: String) { err.append(text) }
    override suspend fun stdin() = ByteArray(0)
    override suspend fun copyStdin(to: OutputStream, limit: StdinLimit) = 0L
    override suspend fun writePhoto(path: String, data: ByteArray, commit: (() -> Unit) -> Unit): String {
        beforeReplace()
        commit { files[path] = data }
        return path
    }
    override suspend fun writeFile(path: String, data: ByteArray): String { files[path] = data; return path }
    override suspend fun readPathKind(path: String): PathKindResult = error("Unexpected path check")
    override val cwd: String? = null
    override val home: String? = null
}
