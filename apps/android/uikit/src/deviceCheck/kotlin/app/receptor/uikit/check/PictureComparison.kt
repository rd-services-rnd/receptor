package app.receptor.uikit.check

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock

class PicturePage(val name: String, val open: () -> Activity)

class PictureComparison(private val instrumentation: Instrumentation, private val run: DeviceCheckRun) {
    private val camera = PictureCamera(instrumentation)
    private val saved = SavedPictures(instrumentation)
    private var mismatchCount = 0

    fun comparePages(listPages: (PictureLook) -> List<PicturePage>) {
        run.check("one changed pixel is a difference", ::verifyOnePixelIsNoticed)
        val drawn = mutableSetOf<String>()
        try {
            PictureLook.prepareScreen(instrumentation.uiAutomation)
            PictureLook.entries.forEach { look ->
                val pages = listPages(look)
                if (pages.isEmpty()) return@forEach
                look.apply(instrumentation.uiAutomation, instrumentation.targetContext)
                pages.forEach { page ->
                    val name = "${page.name}.${look.key}"
                    drawn += name
                    run.check(name) { compare(look, name, page.open) }
                }
            }
        } finally {
            PictureLook.restoreScreen(instrumentation.uiAutomation)
        }
        val unused = saved.names - drawn
        run.check("every saved picture has a page") { check(unused.isEmpty()) { "No page draws $unused" } }
        if (mismatchCount > 0) run.check("the emulator image is the one the pictures came from") {
            check(saved.isFromThisImage) { "The emulator image changed, so every picture may need saving again" }
        }
    }

    private fun compare(look: PictureLook, name: String, open: () -> Activity) {
        val activity = open()
        try {
            val expected = saved.find(name)
            val waitMs = if (expected == null || mismatchCount >= PATIENT_MISMATCHES) SETTLED_WAIT_MS else LONG_WAIT_MS
            val picture = camera.takeSettled(look, waitMs) { expected != null && PictureDifference.isSame(expected, it) }
            val difference = expected?.let { PictureDifference.find(it, picture) }
            if (expected == null || difference != null) {
                mismatchCount++
                saved.saveNew(name, picture)
                difference?.let { saved.saveDifference(name, it) }
                error(difference?.toString() ?: "no saved picture")
            }
        } finally {
            close(activity)
        }
    }

    private fun close(activity: Activity) {
        instrumentation.runOnMainSync(activity::finish)
        val deadline = SystemClock.uptimeMillis() + CLOSE_TIMEOUT_MS
        while (!activity.isDestroyed) {
            check(SystemClock.uptimeMillis() < deadline) { "The page did not close" }
            SystemClock.sleep(POLL_MS)
        }
    }

    private fun verifyOnePixelIsNoticed() {
        val before = Bitmap.createBitmap(PictureLook.LIGHT.widthPx, PictureLook.LIGHT.heightPx, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val after = before.copy(Bitmap.Config.ARGB_8888, true)
        check(PictureDifference.find(before, after) == null) { "Two identical pictures were called different" }
        after.setPixel(3, 5, Color.rgb(255, 255, 254))
        check(PictureDifference.find(before, after).toString() == "1 changed pixels, the first at 3,5") { "One changed pixel was missed" }
    }

    private companion object {
        const val PATIENT_MISMATCHES = 5
        const val SETTLED_WAIT_MS = 2_000L
        const val LONG_WAIT_MS = 5_000L
        const val CLOSE_TIMEOUT_MS = 10_000L
        const val POLL_MS = 20L
    }
}
