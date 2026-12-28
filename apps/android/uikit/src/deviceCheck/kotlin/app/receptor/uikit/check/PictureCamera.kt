package app.receptor.uikit.check

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector

class PictureCamera(private val instrumentation: Instrumentation) {
    fun takeSettled(look: PictureLook, waitMs: Long, isExpected: (Bitmap) -> Boolean): Bitmap {
        val deadline = SystemClock.uptimeMillis() + waitMs
        var last = take(look)
        while (true) {
            SystemClock.sleep(PAUSE_MS)
            val next = take(look)
            val isStill = next.sameAs(last)
            if (isStill && (isExpected(next) || SystemClock.uptimeMillis() >= deadline)) return next
            check(SystemClock.uptimeMillis() < deadline + UNSETTLED_GRACE_MS) { "The page never stopped changing" }
            last = next
        }
    }

    private fun take(look: PictureLook): Bitmap {
        instrumentation.waitForIdleSync()
        val picture = Bitmap.createBitmap(look.widthPx, look.heightPx, Bitmap.Config.ARGB_8888)
        instrumentation.runOnMainSync {
            val canvas = Canvas(picture)
            canvas.drawColor(Color.WHITE)
            WindowInspector.getGlobalWindowViews().filter { it.isShown }.forEach {
                canvas.drawDimBehind(it)
                canvas.drawWindow(it)
            }
        }
        return picture
    }

    private fun Canvas.drawDimBehind(window: View) {
        val params = window.layoutParams as? WindowManager.LayoutParams ?: return
        if (params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) drawColor(Color.argb(params.dimAmount, 0f, 0f, 0f))
    }

    private fun Canvas.drawWindow(window: View) {
        val corner = IntArray(2).also(window::getLocationOnScreen)
        val count = save()
        translate(corner[0].toFloat(), corner[1].toFloat())
        window.draw(this)
        restoreToCount(count)
    }

    private companion object {
        const val PAUSE_MS = 100L
        const val UNSETTLED_GRACE_MS = 5_000L
    }
}
