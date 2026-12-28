package app.receptor.module.screen

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import receptor.core.catchAndRecordFailure
import receptor.core.modules.screen.Point

private const val FADE_MS = 150L

internal class ActingIndicator {
    private class Visible(val manager: WindowManager, val view: View, val agentName: String?, val windowWidth: Int, var onStop: () -> Unit)

    private var visible: Visible? = null

    fun show(service: ScreenService, agentName: String?, onStop: () -> Unit) {
        val manager = service.getSystemService(WindowManager::class.java)
        val windowWidth = manager.currentWindowMetrics.bounds.width()
        val current = visible
        if (current != null && current.agentName == agentName && current.windowWidth == windowWidth) {
            current.onStop = onStop
            return
        }
        hide()
        val view = buildActingPill(service, agentName, windowWidth, ::stop)
        view.alpha = 0f
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = service.resources.getDimensionPixelSize(R.dimen.acting_window_gap)
        }
        manager.addView(view, params)
        visible = Visible(manager, view, agentName, windowWidth, onStop)
        view.animate().alpha(1f).setDuration(FADE_MS).start()
    }

    private fun stop() {
        val stopped = visible ?: return
        hide()
        stopped.onStop()
    }

    fun covers(point: Point): Boolean {
        val view = visible?.view ?: return false
        val origin = IntArray(2)
        view.getLocationOnScreen(origin)
        return covers(point, origin[0], origin[1], view.width, view.height)
    }

    companion object {
        fun covers(point: Point, left: Int, top: Int, width: Int, height: Int): Boolean =
            point.x in left until left + width && point.y in top until top + height
    }

    fun hide() {
        val current = visible ?: return
        visible = null
        ScreenLog::recordFailure.catchAndRecordFailure("Acting indicator removal failed") {
            current.manager.removeView(current.view)
        }
    }
}
