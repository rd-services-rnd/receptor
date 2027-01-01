package app.receptor.broker.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextDecoration
import app.receptor.uikit.theme.ReceptorTheme

@Composable
internal fun LinkedText(@StringRes text: Int, modifier: Modifier = Modifier) {
    Text(
        AnnotatedString.fromHtml(
            stringResource(text),
            linkStyles = TextLinkStyles(SpanStyle(color = ReceptorTheme.colors.accent, textDecoration = TextDecoration.Underline)),
        ),
        style = ReceptorTheme.type.small,
        color = ReceptorTheme.colors.text2,
        modifier = modifier.fillMaxWidth(),
    )
}
