package receptor.core.android

sealed interface BatteryInput {
    val description: String

    data object Missing : BatteryInput { override val description = "?%" }
    class Reading(val levelPercent: Int, val isCharging: Boolean) : BatteryInput {
        override val description = "$levelPercent%" + if (isCharging) " charging" else ""
    }

    companion object {
        const val DEFAULT_LEVEL = -1
        private const val FULL_PERCENT = 100
        const val DEFAULT_SCALE = FULL_PERCENT
        const val DEFAULT_PLUGGED = 0

        fun parse(level: Int, scale: Int, readPlugged: () -> Int): BatteryInput {
            if (scale <= 0 || level !in 0..scale) return Missing
            val percent = (level.toLong() * FULL_PERCENT / scale).toInt()
            return Reading(percent, readPlugged() != DEFAULT_PLUGGED)
        }
    }
}
