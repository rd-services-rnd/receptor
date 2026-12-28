package receptor.shell

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FileTreesTest {
    private val root: File = Files.createTempDirectory("receptor-file-trees").toFile()

    @AfterTest fun deleteRoot() {
        root.deleteRecursively()
    }

    private fun createTreeTooDeepForOnePath(dir: File) {
        val top = File(dir, "deep").toPath()
        Files.createDirectory(top)
        Files.writeString(top.resolve("last"), "kept")
        repeat(10) {
            val next = File(dir, "next").toPath()
            val bottom = (1..300).fold(next) { path, _ -> path.resolve("dd") }
            Files.createDirectories(bottom)
            Files.move(top, bottom.resolve("deep"))
            Files.move(next, top)
        }
    }

    @Test fun aTreeDeeperThanAPathCanNameIsDeletedAndNothingBesideItIs() {
        val home = File(root, "home").apply { mkdirs() }
        val beside = File(root, "beside").apply { writeText("b") }
        createTreeTooDeepForOnePath(home)
        File(home, "deleting-1").writeText("already here")
        FileTrees.deleteContentsWithoutFollowingLinks(home.toPath())
        assertEquals(emptyList(), home.list().orEmpty().toList())
        createTreeTooDeepForOnePath(home)
        FileTrees.deleteWithoutFollowingLinks(home.toPath())
        assertEquals(listOf(beside), root.listFiles().orEmpty().toList())
        assertTrue(beside.isFile)
    }

    @Test fun anEntryAnotherProcessDeletesDuringTheWalkCountsAsGone() {
        val dir = File(root, "jobs").apply { mkdirs() }
        listOf("a", "b", "c").forEach { File(dir, it).writeText(it) }
        val visited = mutableListOf<String>()
        FileTrees.walkRestoringOwnerAccess(dir.toPath(), visitFile = { file, _ ->
            if (visited.isEmpty()) dir.listFiles().orEmpty().filter { it.toPath() != file }.forEach(File::delete)
            visited += file.fileName.toString()
        })
        assertEquals(1, visited.size)
    }
}
