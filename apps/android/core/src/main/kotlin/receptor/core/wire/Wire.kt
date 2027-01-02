package receptor.core.wire

import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson
import receptor.core.sandbox.SandboxSlot

object Wire {
    const val SOCKET_VARIABLE = "RECEPTOR_SOCKET"
    private const val ABSTRACT_SOCKET_PREFIX = "@"

    fun toSocketVariableValue(socketName: String): String = ABSTRACT_SOCKET_PREFIX + socketName
    const val ATTACH_DESCRIPTOR = "app.receptor.IAttach"
    const val BROKER_PACKAGE = "app.receptor.broker"
    const val FRONT_SHELL_PACKAGE = "app.receptor.runtime"
    val RECEPTOR_PACKAGES = setOf(BROKER_PACKAGE, FRONT_SHELL_PACKAGE) + SandboxSlot.packageNames
    const val ATTACH_ACCEPTED = 1
    const val ATTACH_REFUSED = 0
    const val VERSION = 1
    const val OP_COMMAND = "cmd"
    const val SHARED_STORAGE = "/storage"
    const val SHARED_STORAGE_LINK = "/sdcard"
    const val PATH_KIND_FILE = "file"
    const val PATH_KIND_FOLDER = "folder"
    const val PATH_KIND_MISSING = "missing"
    const val PATH_KIND_OTHER = "other"

    fun encode(frame: Frame): String = ReceptorJson.encodeToString(Frame.serializer(), frame)
    fun decodeFrame(line: String): Frame = ReceptorJson.decodeFromString(Frame.serializer(), line)
}

@Serializable
data class Frame(
    val t: String,
    val d: String? = null,
    val c: Int? = null,
    val path: String? = null,
) {
    companion object {
        const val ERR = "err"
        const val EXIT = "exit"
        const val OUT = "out"
        const val ASK_STDIN = "stdin"
        const val STDIN_DATA = "in"
        const val STDIN_END = "eof"
        const val PHOTO_STAGE = "photo-stage"
        const val PHOTO_READY = "photo-ready"
        const val PHOTO_COMMIT = "photo-commit"
        const val PHOTO_SAVED = "photo-saved"
        const val PHOTO_DISCARD = "photo-discard"
        const val FILE_NEW = "fnew"
        const val FILE_OPEN = "fopen"
        const val FILE_DATA = "fdata"
        const val FILE_CLOSE = "fclose"
        const val ASK_PATH_KIND = "pathkind"
        const val PATH_KIND = "kind"
    }
}
