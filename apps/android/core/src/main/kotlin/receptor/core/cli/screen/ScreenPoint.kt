package receptor.core.cli.screen

import receptor.core.Exit
import receptor.core.cli.CommandFailure

data class ScreenPoint(val x: Int, val y: Int) {
    companion object {
        fun parse(text: String): ScreenPoint {
            val p = text.split(',').map { it.trim().toIntOrNull() ?: throw CommandFailure(Exit.USAGE, "points look like 540,1200") }
            if (p.size != 2) throw CommandFailure(Exit.USAGE, "points look like 540,1200")
            return ScreenPoint(p[0], p[1])
        }
    }
}
