package receptor.core.mcp

import receptor.core.findText
import kotlinx.serialization.json.JsonObject

class ViewInput private constructor(
    val path: String,
    val crop: Result<Crop?>,
    val maxPx: Int,
    val lines: Result<LineRange>,
) {
    data class Crop(val x: Int, val y: Int, val width: Int, val height: Int) {
        fun toIntArray() = intArrayOf(x, y, width, height)
    }

    data class LineRange(val first: Int, val last: Int)

    companion object {
        const val DEFAULT_MAX_PX = 1568
        const val SMALLEST_MAX_PX = 64
        const val LARGEST_MAX_PX = 4096
        const val DEFAULT_LINES = 200

        fun parse(args: JsonObject, recordInputFailure: (String) -> Unit): ViewInput {
            val path = args.findText("path")?.takeIf { it.isNotBlank() } ?: throw ToolInputException("path is required")
            return ViewInput(
                path,
                runCatching { args.findText("crop")?.let(::parseCrop) }.onFailure { recordInputFailure("Invalid view crop") },
                (args.int("max_px") ?: DEFAULT_MAX_PX).coerceIn(SMALLEST_MAX_PX, LARGEST_MAX_PX),
                runCatching { args.findText("lines")?.let(::parseLines) ?: LineRange(1, DEFAULT_LINES) }.onFailure { recordInputFailure("Invalid view lines") },
            )
        }

        private fun parseCrop(spec: String): Crop {
            val values = spec.split(',').map { it.trim().toIntOrNull() ?: throw ToolInputException("crop is x,y,w,h in pixels") }
            if (values.size != 4) throw ToolInputException("crop is x,y,w,h in pixels")
            return Crop(values[0], values[1], values[2], values[3])
        }

        private fun parseLines(spec: String): LineRange {
            val m = Regex("^(\\d+)(?:-(\\d*))?$").find(spec.trim()) ?: throw ToolInputException("lines looks like \"100-200\"")
            val first = m.groupValues[1].toInt().coerceAtLeast(1)
            val last = m.groupValues[2].ifEmpty { null }?.toInt() ?: (first + DEFAULT_LINES - 1)
            if (last < first) throw ToolInputException("lines: the end comes before the start")
            return LineRange(first, last)
        }
    }
}
