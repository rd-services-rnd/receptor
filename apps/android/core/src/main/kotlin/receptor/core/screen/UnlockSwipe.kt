package receptor.core.screen

data class UnlockSwipe(val xPx: Float, val fromYPx: Float, val toYPx: Float, val durationMs: Long) {
    companion object {
        fun listPathsAvoidingFingerprintSensor(widthPx: Int, heightPx: Int): List<UnlockSwipe> {
            val w = widthPx.toFloat()
            val h = heightPx.toFloat()
            return listOf(
                UnlockSwipe(0.2f * w, 0.70f * h, 0.20f * h, 300),
                UnlockSwipe(0.5f * w, 0.60f * h, 0.15f * h, 300),
                UnlockSwipe(0.8f * w, 0.72f * h, 0.20f * h, 300),
                UnlockSwipe(0.5f * w, 0.85f * h, 0.30f * h, 500),
            )
        }
    }
}
