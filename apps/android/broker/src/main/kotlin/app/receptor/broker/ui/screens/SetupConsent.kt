package app.receptor.broker.ui.screens

import app.receptor.uikit.page.DecisionPage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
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
        Gap(Dimens.itemGap)
        ConsentStatement(Glyphs.lock, stringResource(R.string.setup_nothing_shared))
        LearnMore(stringResource(R.string.setup_welcome_more))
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
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.unit),
    )
}

@Composable
internal fun ConsentStatement(icon: Int, text: String) {
    Row(Modifier.padding(horizontal = Dimens.unit), horizontalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
        val line = with(LocalDensity.current) { ReceptorTheme.type.body.lineHeight.toDp() }
        Box(Modifier.height(line), Alignment.Center) { Icon(icon) }
        Text(text, style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text)
    }
}
