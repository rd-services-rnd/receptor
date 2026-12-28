package app.receptor.broker.approval

import app.receptor.uikit.R as KitR
import app.receptor.broker.ApprovalActivity
import app.receptor.broker.R

private val ApprovalActivity.night get() = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
    android.content.res.Configuration.UI_MODE_NIGHT_YES

internal fun ApprovalActivity.firstPaintPage(): Int =
    getColor(if (night) android.R.color.system_surface_container_dark else android.R.color.system_surface_container_light)

internal fun ApprovalActivity.firstPaintBar(): android.view.View {
    val dp = resources.displayMetrics.density
    val text = getColor(if (night) android.R.color.system_on_surface_dark else android.R.color.system_on_surface_light)
    val row = android.widget.LinearLayout(this).apply {
        orientation = android.widget.LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding((16 * dp).toInt(), 0, 0, 0)
        addView(android.widget.ImageView(context).apply {
            setImageResource(KitR.drawable.ic_mark)
            setColorFilter(text)
        }, android.widget.LinearLayout.LayoutParams((24 * dp).toInt(), (24 * dp).toInt()))
        addView(android.widget.TextView(context).apply {
            this.text = getString(R.string.common_receptor)
            setTextColor(text)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding((8 * dp).toInt(), 0, 0, 0)
        })
    }
    val frame = android.widget.FrameLayout(this)
    frame.addView(row, android.widget.FrameLayout.LayoutParams(-1, (64 * dp).toInt()))
    frame.setOnApplyWindowInsetsListener { v, insets ->
        v.setPadding(0, insets.getInsets(android.view.WindowInsets.Type.statusBars()).top, 0, 0)
        insets
    }
    return frame
}
