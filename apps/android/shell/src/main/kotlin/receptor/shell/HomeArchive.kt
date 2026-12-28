package receptor.shell

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE

class HomeArchive(home: java.io.File) {
    private val root: Path = home.toPath()

    private fun requireHomeDirectory() {
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) throw IOException("tar home is not a folder")
    }

    fun write(output: OutputStream) {
        requireHomeDirectory()
        FileTrees.walkRestoringOwnerAccess(
            root,
            enterDirectory = { dir ->
                if (dir != root) writeEntry(output, dir, TarHeader.Type.FOLDER, 0, FOLDER_MODE, "")
            },
            visitFile = { file, attrs ->
                when {
                    attrs.isSymbolicLink -> writeEntry(output, file, TarHeader.Type.LINK, 0, FILE_MODE, Files.readSymbolicLink(file).toString())
                    attrs.isRegularFile -> {
                        val mode = if (Files.isExecutable(file)) EXECUTABLE_MODE else FILE_MODE
                        writeEntry(output, file, TarHeader.Type.FILE, attrs.size(), mode, "")
                        copyFile(file, attrs.size(), output)
                    }
                }
            },
        )
        output.write(ByteArray(TarHeader.BLOCK_BYTES * END_BLOCKS))
        output.flush()
    }

    fun read(input: InputStream) {
        requireHomeDirectory()
        val links = mutableListOf<Pair<Path, String>>()
        var extended = emptyMap<String, String>()
        while (true) {
            val block = readExactly(input, TarHeader.BLOCK_BYTES)
            if (TarHeader.isEnd(block)) break
            val header = TarHeader.parse(block)
            if (header.type == TarHeader.Type.EXTENDED) {
                extended = readExtended(input, header.size)
                continue
            }
            val name = extended[PAX_PATH] ?: header.name
            val linkName = extended[PAX_LINK] ?: header.linkName
            extended = emptyMap()
            val target = resolveInside(name)
            when (header.type) {
                TarHeader.Type.FILE -> readFile(input, target, header)
                TarHeader.Type.FOLDER -> createFolders(target).also { skip(input, header.size) }
                TarHeader.Type.LINK -> links.add(target to linkName).also { skip(input, header.size) }
                else -> skip(input, header.size)
            }
        }
        links.forEach { (target, linkName) ->
            createFolders(requireParent(target))
            Files.createSymbolicLink(target, root.fileSystem.getPath(linkName))
        }
    }

    private fun writeEntry(output: OutputStream, path: Path, type: TarHeader.Type, size: Long, mode: Int, linkName: String) {
        val name = root.relativize(path).joinToString(SEPARATOR) + if (type == TarHeader.Type.FOLDER) SEPARATOR else ""
        if (!TarHeader.fits(name) || !TarHeader.fits(linkName)) writeExtended(output, name, linkName)
        val header = TarHeader(name.takeIf(TarHeader::fits) ?: LONG_NAME, type, size, mode, linkName.takeIf(TarHeader::fits) ?: LONG_NAME)
        output.write(header.toBlock())
    }

    private fun writeExtended(output: OutputStream, name: String, linkName: String) {
        val records = buildString {
            append(toRecord(PAX_PATH, name))
            if (linkName.isNotEmpty()) append(toRecord(PAX_LINK, linkName))
        }.toByteArray(UTF_8)
        output.write(TarHeader(LONG_NAME, TarHeader.Type.EXTENDED, records.size.toLong(), FILE_MODE, "").toBlock())
        output.write(records)
        output.write(ByteArray(TarHeader.countPadding(records.size.toLong())))
    }

    private fun toRecord(key: String, value: String): String {
        val body = " $key=$value\n"
        var length = body.toByteArray(UTF_8).size
        while ((length.toString() + body).toByteArray(UTF_8).size != length) length = (length.toString() + body).toByteArray(UTF_8).size
        return length.toString() + body
    }

    private fun readExtended(input: InputStream, size: Long): Map<String, String> {
        if (size > MAX_EXTENDED_BYTES) throw IOException("tar extended header too long")
        val bytes = readExactly(input, size.toInt())
        skip(input, 0, TarHeader.countPadding(size).toLong())
        return buildMap {
            var start = 0
            while (start < bytes.size) {
                var space = start
                while (space < bytes.size && bytes[space].toInt() in '0'.code..'9'.code) space++
                if (space == start || space == bytes.size || bytes[space] != ' '.code.toByte()) throw IOException("invalid tar record length")
                val length = String(bytes, start, space - start, UTF_8).toIntOrNull()
                    ?: throw IOException("invalid tar record length")
                if (length <= space - start + 2 || length > bytes.size - start) throw IOException("invalid tar record length")
                val end = start + length
                if (bytes[end - 1] != '\n'.code.toByte()) throw IOException("invalid tar record ending")
                val record = String(bytes, space + 1, end - space - 2, UTF_8)
                val separator = record.indexOf('=')
                if (separator <= 0) throw IOException("invalid tar record key")
                put(record.substring(0, separator), record.substring(separator + 1))
                start = end
            }
        }
    }

    private fun readFile(input: InputStream, target: Path, header: TarHeader) {
        createFolders(requireParent(target))
        Files.newOutputStream(target, CREATE_NEW, WRITE).use { out ->
            var left = header.size
            val buffer = ByteArray(COPY_BYTES)
            while (left > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (read < 0) throw IOException("tar file ended early")
                out.write(buffer, 0, read)
                left -= read
            }
        }
        if (header.mode and OWNER_EXECUTE != 0) target.toFile().setExecutable(true, true)
        skip(input, 0, TarHeader.countPadding(header.size).toLong())
    }

    private fun resolveInside(name: String): Path {
        val parts = name.trimEnd('/').split('/')
        if (name.startsWith('/') || parts.any { it.isEmpty() || it == "." || it == ".." }) throw IOException("tar entry outside the home")
        return parts.fold(root) { path, part -> path.resolve(part) }
    }

    private fun requireParent(target: Path): Path = target.parent ?: throw IOException("tar entry without a folder")

    private fun createFolders(target: Path) {
        if (target == root) return
        createFolders(requireParent(target))
        if (Files.isDirectory(target, NOFOLLOW_LINKS)) return
        Files.createDirectory(target)
    }

    private fun skip(input: InputStream, size: Long, padding: Long = TarHeader.countPadding(size).toLong()) {
        var left = size + padding
        val buffer = ByteArray(COPY_BYTES)
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (read < 0) throw IOException("tar stream ended early")
            left -= read
        }
    }

    private fun readExactly(input: InputStream, size: Int): ByteArray {
        val bytes = ByteArray(size)
        var at = 0
        while (at < size) {
            val read = input.read(bytes, at, size - at)
            if (read < 0) throw IOException("tar stream ended early")
            at += read
        }
        return bytes
    }

    private fun copyFile(file: Path, size: Long, output: OutputStream) {
        Files.newInputStream(file).use { input ->
            var left = size
            val buffer = ByteArray(COPY_BYTES)
            while (left > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (read < 0) throw IOException("file shrank while it was archived")
                output.write(buffer, 0, read)
                left -= read
            }
        }
        output.write(ByteArray(TarHeader.countPadding(size)))
    }

    private companion object {
        const val SEPARATOR = "/"
        const val LONG_NAME = "././@LongLink"
        const val PAX_PATH = "path"
        const val PAX_LINK = "linkpath"
        const val END_BLOCKS = 2
        const val MAX_EXTENDED_BYTES = 64 * 1024L
        const val COPY_BYTES = 64 * 1024
        const val FOLDER_MODE = 0b111_101_101
        const val FILE_MODE = 0b110_100_100
        const val EXECUTABLE_MODE = 0b111_101_101
        const val OWNER_EXECUTE = 0b001_000_000
    }
}
