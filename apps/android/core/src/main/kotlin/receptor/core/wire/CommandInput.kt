package receptor.core.wire

import receptor.core.files.PathKind
import java.util.Base64

sealed interface CommandInput {
    class Data(val bytes: Result<ByteArray>) : CommandInput
    data object End : CommandInput
    class PathKindAnswer(val kind: Result<PathKind>) : CommandInput
    data object PhotoReady : CommandInput
    data object PhotoSaved : CommandInput
    data object Ignore : CommandInput

    companion object {
        fun parse(line: String, recordInputFailure: (String) -> Unit): CommandInput {
            val frame = Wire.decodeFrame(line)
            return when (frame.t) {
                Frame.STDIN_DATA -> Data(runCatching { Base64.getDecoder().decode(frame.d.orEmpty()) }.onFailure { recordInputFailure("Invalid stdin encoding") })
                Frame.STDIN_END -> End
                Frame.PHOTO_READY -> PhotoReady
                Frame.PHOTO_SAVED -> PhotoSaved
                Frame.PATH_KIND -> PathKindAnswer(runCatching { parsePathKind(frame.d) }.onFailure { recordInputFailure("Invalid path kind") })
                else -> Ignore
            }
        }

        private fun parsePathKind(name: String?): PathKind = when (name) {
            Wire.PATH_KIND_FILE -> PathKind.FILE
            Wire.PATH_KIND_FOLDER -> PathKind.FOLDER
            Wire.PATH_KIND_MISSING -> PathKind.MISSING
            Wire.PATH_KIND_OTHER -> PathKind.OTHER
            else -> throw IllegalArgumentException("Unknown path kind")
        }
    }
}
