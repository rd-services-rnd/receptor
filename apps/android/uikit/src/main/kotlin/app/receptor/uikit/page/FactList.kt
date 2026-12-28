package app.receptor.uikit.page

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.receptor.uikit.theme.ReceptorTheme

private const val BULLET = "•"

@Composable
fun FactList(facts: List<AnnotatedString>) = Card {
    val style = ReceptorTheme.type.body
    facts.forEachIndexed { index, fact ->
        if (index > 0) Gap(8.dp)
        Row {
            Text(BULLET, Modifier.width(20.dp).clearAndSetSemantics {}, style = style, color = ReceptorTheme.colors.text2)
            Text(fact, style = style, color = ReceptorTheme.colors.text)
        }
    }
}
