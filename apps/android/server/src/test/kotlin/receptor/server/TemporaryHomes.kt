package receptor.server

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest

abstract class TemporaryHomes {
    private val folders = mutableListOf<Path>()

    protected fun createTestFolder(prefix: String): File =
        Files.createTempDirectory(prefix).also(folders::add).toFile()

    @AfterTest
    @OptIn(ExperimentalPathApi::class)
    fun deleteTestFolders() {
        for (folder in folders) folder.deleteRecursively()
    }
}
