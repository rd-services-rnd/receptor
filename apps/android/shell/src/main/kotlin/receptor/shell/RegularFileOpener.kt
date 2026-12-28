package receptor.shell

import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

fun interface RegularFileOpener {
    fun openRegular(file: File): FileInputStream?

    companion object {
        val CHECK_THEN_OPEN = RegularFileOpener { file ->
            val path = file.toPath()
            if (Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.isReadable(path)) FileInputStream(file) else null
        }
    }
}
