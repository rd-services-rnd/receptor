package app.receptor.broker.ui.screens.abilities

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.R
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.theme.ReceptorTheme

@Composable
internal fun ReportedByShell() {
    Text(stringResource(R.string.connect_reported_by_shell), style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
}

@Composable
internal fun ReportedByShellCode(text: String) {
    CodeBlock(text)
    ReportedByShell()
}
