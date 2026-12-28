package receptor.core.sandbox

object CodeSandboxLimits {
    const val REQUEST_MAX_BYTES = 393_216
    const val RUN_FRAME_MAX_BYTES = 524_288
    const val VIEW_MAX_BYTES = 8_388_608
    const val VIEW_TEXT_MAX_BYTES = 16_384
    const val FILE_IDLE_TIMEOUT_MS = 30_000L
    const val FILE_DEADLINE_MS = 3_600_000L
}
