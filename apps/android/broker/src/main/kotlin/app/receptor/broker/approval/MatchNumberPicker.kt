package app.receptor.broker.approval

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.control.TonalButton
import receptor.core.auth.MatchNumber

@Composable
internal fun MatchNumberPicker(match: MatchNumber, onRight: (String) -> Unit, onWrong: (String) -> Unit, armKey: Any) {
    Text(stringResource(R.string.approval_match_question), style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text, modifier = Modifier.padding(horizontal = Dimens.unit))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.stackGap)) {
        match.choices.forEach { choice ->
            TonalButton(choice, { if (match.isAnswer(choice)) onRight(choice) else onWrong(choice) }, Modifier.weight(1f), arming = true, armKey = armKey)
        }
    }
}
