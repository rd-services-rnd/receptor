package app.receptor.broker.shared

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.shared.FileFacts
import receptor.core.shared.FilePlace
import receptor.core.shared.FileReachText
import java.io.File
import java.io.InputStream

internal class OwnFolderPlace(home: File) : FilePlace {
    private val root = home.canonicalFile

    override suspend fun find(parts: List<String>): FileFacts? = withContext(Dispatchers.IO) { findFile(parts)?.let(::readFacts) }

    override suspend fun list(parts: List<String>): List<FileFacts> = withContext(Dispatchers.IO) { getFile(parts).listFiles().orEmpty().map(::readFacts) }

    override suspend fun <T> read(parts: List<String>, use: suspend (InputStream) -> T): T =
        withContext(Dispatchers.IO) { getFile(parts).inputStream().use { use(it) } }

    private fun getFile(parts: List<String>): File = findFile(parts) ?: throw FileReachText.buildMissing(parts.joinToString("/"))

    private fun findFile(parts: List<String>): File? {
        if (parts.isEmpty()) return root.also { it.mkdirs() }
        return File(root, parts.joinToString("/")).canonicalFile.takeIf { it.toPath().startsWith(root.toPath()) && it.exists() }
    }

    private fun readFacts(file: File) = FileFacts(file.name, file.isDirectory, file.length(), file.lastModified())
}
