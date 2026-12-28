package app.receptor.uikit.page

import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.measureWidestText
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val LABEL_COLUMN_MAX_SHARE = 0.4f

internal sealed interface FieldLayout {
    data class Beside(val labelColumn: Dp) : FieldLayout

    data object Stacked : FieldLayout

    companion object {
        fun forOne(labelWidth: Dp, fontScale: Float): FieldLayout =
            if (isRowStacked(fontScale) || labelWidth + Dimens.labelGap > Dimens.fieldLabel) Stacked else Beside(Dimens.fieldLabel)

        fun forList(widestLabel: Dp, listWidth: Dp, fontScale: Float): FieldLayout {
            if (isRowStacked(fontScale)) return Stacked
            val column = maxOf(Dimens.fieldLabel, widestLabel + Dimens.labelGap)
            val widestColumn = maxOf(Dimens.fieldLabel, listWidth * LABEL_COLUMN_MAX_SHARE)
            return if (column > widestColumn) Stacked else Beside(column)
        }
    }
}

@Composable
fun Field(label: String, value: AnnotatedString, modifier: Modifier = Modifier, supportingText: String? = null) {
    FieldRow(label, value, FieldLayout.forOne(measureWidestLabel(listOf(label)), LocalDensity.current.fontScale), modifier, supportingText)
}

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier, supportingText: String? = null) =
    Field(label, AnnotatedString(value), modifier, supportingText)

@Composable
fun FieldList(fields: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val widestLabel = measureWidestLabel(fields.map { it.first })
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val layout = FieldLayout.forList(widestLabel, maxWidth, fontScale)
        Column(Modifier.fillMaxWidth()) { fields.forEach { (label, value) -> FieldRow(label, AnnotatedString(value), layout) } }
    }
}

@Composable
private fun measureWidestLabel(labels: List<String>): Dp = measureWidestText(labels, ReceptorTheme.type.small)

@Composable
private fun FieldRow(label: String, value: AnnotatedString, layout: FieldLayout, modifier: Modifier = Modifier, supportingText: String? = null) {
    val style = ReceptorTheme.type.small
    @Composable
    fun Value(modifier: Modifier = Modifier) {
        if (supportingText == null) {
            Text(value, style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text, modifier = modifier)
        } else Column(modifier) {
            Text(value, style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text)
            Text(supportingText, style = style, color = ReceptorTheme.colors.text2)
        }
    }
    when (layout) {
        FieldLayout.Stacked -> Column(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(label, style = style, color = ReceptorTheme.colors.text2)
            Value()
        }
        is FieldLayout.Beside -> Row(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(
                label,
                style = style,
                color = ReceptorTheme.colors.text2,
                modifier = Modifier.width(layout.labelColumn).alignByBaseline(),
            )
            Value(Modifier.weight(1f).alignByBaseline())
        }
    }
}
