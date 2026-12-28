package app.receptor.uikit.check

import android.app.UiAutomation
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.util.DisplayMetrics

enum class PictureLook(
    val key: String,
    private val isDark: Boolean,
    private val fontScale: Float,
    val widthPx: Int = 720,
    val heightPx: Int = 4_000,
    val drawsOnlyScreens: Boolean = false,
) {
    LIGHT("light", false, 1f),
    DARK("dark", true, 1f),
    LIGHT_LARGE("light-large", false, 2f),
    DARK_LARGE("dark-large", true, 2f),
    WIDE("wide", false, 1f, widthPx = 2_240, heightPx = 1_400, drawsOnlyScreens = true),
    SHORT("short", false, 1f, widthPx = 1_600, heightPx = 720, drawsOnlyScreens = true),
    ;

    fun apply(automation: UiAutomation, context: Context) {
        automation.runShell("wm size ${widthPx}x$heightPx")
        automation.runShell("cmd uimode night ${if (isDark) "yes" else "no"}")
        automation.runShell("settings put system font_scale $fontScale")
        val deadline = SystemClock.uptimeMillis() + APPLY_TIMEOUT_MS
        while (!isApplied(context.resources.configuration)) {
            check(SystemClock.uptimeMillis() < deadline) { "The phone did not change to the $key look" }
            SystemClock.sleep(POLL_MS)
        }
    }

    private fun isApplied(now: Configuration): Boolean =
        now.isNightModeActive == isDark && now.fontScale == fontScale && now.densityDpi == DENSITY_DPI &&
            now.screenWidthDp == widthPx * DisplayMetrics.DENSITY_DEFAULT / DENSITY_DPI

    companion object {
        private const val DENSITY_DPI = 280
        private const val APPLY_TIMEOUT_MS = 15_000L
        private const val POLL_MS = 100L

        fun prepareScreen(automation: UiAutomation) {
            automation.runShell("settings put global animator_duration_scale 0")
            automation.runShell("settings put global window_animation_scale 0")
            automation.runShell("settings put global transition_animation_scale 0")
            automation.runShell("wm density $DENSITY_DPI")
            automation.runShell("wm dismiss-keyguard")
        }

        fun restoreScreen(automation: UiAutomation) {
            automation.runShell("wm size reset")
            automation.runShell("wm density reset")
            automation.runShell("cmd uimode night no")
            automation.runShell("settings put system font_scale 1.0")
            listOf("animator_duration", "window_animation", "transition_animation").forEach {
                automation.runShell("settings put global ${it}_scale 1")
            }
        }

        private fun UiAutomation.runShell(command: String) {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(executeShellCommand(command)).use { it.readBytes() }
        }
    }
}
