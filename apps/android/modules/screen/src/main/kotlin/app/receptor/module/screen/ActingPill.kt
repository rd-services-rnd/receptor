package app.receptor.module.screen

import android.annotation.SuppressLint
import android.content.Context
import android.text.BidiFormatter
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

private const val STACKED_LABEL_LINES = 3
private const val SHORTEST_NAME_EMS = 6

@SuppressLint("InflateParams")
internal fun buildActingPill(context: Context, agentName: String?, windowWidth: Int, onStop: () -> Unit): View {
    val pill = LayoutInflater.from(context).inflate(R.layout.acting_pill, null) as LinearLayout
    val label = pill.findViewById<TextView>(R.id.acting_label)
    label.text = agentName?.let(context::toActingText) ?: context.getString(R.string.pill_using_phone)
    pill.findViewById<Button>(R.id.acting_stop).setOnClickListener { onStop() }
    val availableWidth = windowWidth - 2 * context.resources.getDimensionPixelSize(R.dimen.acting_side_gap)
    if (agentName != null) pill.shortenNameToFit(label, agentName, availableWidth)
    pill.stackWhenWiderThan(availableWidth)
    return pill
}

private fun Context.toActingText(agentName: String): String =
    getString(R.string.pill_named, BidiFormatter.getInstance().unicodeWrap(agentName))

private fun LinearLayout.shortenNameToFit(label: TextView, agentName: String, availableWidth: Int) {
    val excess = measureOneLine() - availableWidth
    if (excess <= 0) return
    val nameWidth = label.paint.measureText(agentName) - excess
    if (nameWidth < label.textSize * SHORTEST_NAME_EMS) return
    label.text = context.toActingText(TextUtils.ellipsize(agentName, label.paint, nameWidth, TextUtils.TruncateAt.END).toString())
}

private fun View.measureOneLine(): Int {
    measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
    return measuredWidth
}

private fun LinearLayout.stackWhenWiderThan(availableWidth: Int) {
    if (measureOneLine() <= availableWidth) return
    val side = resources.getDimensionPixelSize(R.dimen.acting_inset)
    orientation = LinearLayout.VERTICAL
    findViewById<TextView>(R.id.acting_label).apply {
        maxWidth = availableWidth - 2 * side
        maxLines = STACKED_LABEL_LINES
    }
    setPaddingRelative(
        side, resources.getDimensionPixelSize(R.dimen.acting_stacked_top), side, resources.getDimensionPixelSize(R.dimen.acting_stacked_bottom),
    )
}
