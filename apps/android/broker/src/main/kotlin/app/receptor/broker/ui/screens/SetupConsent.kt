package app.receptor.broker.ui.screens

import app.receptor.uikit.page.pageColumn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
internal fun SetupConsent(onContinue: () -> Unit) {
    val colors = ReceptorTheme.colors
    val type = ReceptorTheme.type
    Column(
        Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().navigationBarsPadding()
            .pageColumn().padding(horizontal = Dimens.margin),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Icon(R.drawable.ic_receptor, colors.text, Dimens.consentMark)
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = Dimens.stackGap)) {
            Text(stringResource(R.string.setup_consent_title), style = type.state, color = colors.text)
            Gap(Dimens.inset)
            ConsentStatements()
            Gap(Dimens.inset)
            OwnerControls()
            Gap(Dimens.inset)
            ConsentAgreement()
            Gap(Dimens.stackGap)
            FilledButton(stringResource(R.string.setup_continue), onContinue, Modifier.fillMaxWidth())
        }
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
