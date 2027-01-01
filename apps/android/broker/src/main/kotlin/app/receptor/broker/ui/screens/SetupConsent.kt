package app.receptor.broker.ui.screens

import app.receptor.uikit.page.ShortPage
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.ui.LinkedText
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Para

@Composable
internal fun SetupConsent(isWithoutAccount: Boolean, onUp: (() -> Unit)?, onContinue: () -> Unit) {
    ShortPage(stringResource(if (isWithoutAccount) R.string.setup_consent_without_account else R.string.setup_consent_title), onUp, actions = {
        ConsentAgreement()
        FilledButton(stringResource(R.string.setup_continue), onContinue, Modifier.fillMaxWidth())
    }) {
        Para(stringResource(R.string.setup_consent_scope))
    }
}

@Composable
internal fun ConsentAgreement() {
    LinkedText(R.string.setup_consent_agreement, Modifier.padding(horizontal = Dimens.unit))
}
