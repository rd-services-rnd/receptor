package app.receptor.broker.ui.screens

import app.receptor.uikit.page.DecisionPage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import app.receptor.broker.R
import app.receptor.broker.ui.LearnMore
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.Gap
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorTheme

@Composable
internal fun SetupConsent(onUp: (() -> Unit)?, onContinue: () -> Unit) {
    DecisionPage(stringResource(R.string.setup_consent_title), onUp, actions = {
        ConsentAgreement()
        FilledButton(stringResource(R.string.setup_continue), onContinue, Modifier.fillMaxWidth())
    }) {
        ConsentStatements()
        Gap(Dimens.inset)
        OwnerControls()
    }
}

@Composable
internal fun ConsentStatements() {
    ConsentStatement(Glyphs.eye, stringResource(R.string.setup_consent_access))
    Gap(Dimens.itemGap)
    ConsentStatement(Glyphs.upRight, stringResource(R.string.setup_consent_sharing))
}

@Composable
internal fun ConsentAgreement() {
    Text(
        AnnotatedString.fromHtml(
            stringResource(R.string.setup_consent_agreement),
            linkStyles = TextLinkStyles(SpanStyle(color = ReceptorTheme.colors.accent, textDecoration = TextDecoration.Underline)),
        ),
        style = ReceptorTheme.type.small,
        color = ReceptorTheme.colors.text2,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun OwnerControls() {
    val controls = listOf(
        R.string.setup_this_phone to R.string.setup_welcome_phone,
        R.string.setup_each_agent to R.string.setup_welcome_agent,
        R.string.setup_activity_pause to R.string.setup_welcome_activity,
    )
    Card {
        controls.forEachIndexed { index, (title, body) ->
            if (index > 0) Gap(Dimens.itemGap)
            Column {
                Text(stringResource(title), style = ReceptorTheme.type.bodyMedium, color = ReceptorTheme.colors.text)
                Text(stringResource(body), style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2)
            }
        }
    }
    LearnMore(stringResource(R.string.setup_welcome_more))
}

@Composable
internal fun ConsentStatement(icon: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
        Icon(icon)
        Text(text, style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text)
    }
}
