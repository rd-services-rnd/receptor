package app.receptor.broker

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class BrokerSourceTree private constructor(private val root: File, private val minimum: Int) {
    fun listFiles(): List<File> {
        val files = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(files.size >= minimum, "Expected at least $minimum Kotlin files under $root, found ${files.size}")
        return files
    }

    companion object {
        private val root = File("src/main/kotlin/app/receptor/broker")
        val broker = BrokerSourceTree(root, 316)
        val screens = BrokerSourceTree(root.resolve("ui/screens"), 71)
        val remote = BrokerSourceTree(root.resolve("remote"), 5)

        fun get(name: String): File {
            val matches = broker.listFiles().filter { it.name == name }
            assertEquals(1, matches.size, "Expected one $name, found $matches")
            return matches.single()
        }
    }
}
