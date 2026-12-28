package receptor.core.files

import receptor.core.sha256Hex

object ContentStamp {
    data class FileState(val path: String, val sizeBytes: Long, val modifiedNs: Long, val changedNs: Long)

    fun build(root: String, files: List<FileState>): String = sha256Hex(
        (listOf(root) + files.sortedBy { it.path }.map { "${it.sizeBytes} ${it.modifiedNs} ${it.changedNs} ${it.path}" }).joinToString("\u0000"),
    )
}
