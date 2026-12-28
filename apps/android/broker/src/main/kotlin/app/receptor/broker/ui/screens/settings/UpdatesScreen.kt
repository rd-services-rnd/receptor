package app.receptor.broker.ui.screens.settings

import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.broker.ui.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.BrokerApp
import app.receptor.broker.phone.BuildInfo
import app.receptor.broker.R

internal fun versionLine(context: android.content.Context, name: String, pkg: String): String =
    BuildInfo.findInstalled(context, pkg)?.let { context.getString(R.string.settings_version_line, name, it.version, it.code.toString()) }
        ?: context.getString(R.string.settings_not_installed, name)

@Composable
fun UpdatesScreen(nav: Nav, tick: Long) {
    val context = LocalContext.current
    val app = BrokerApp.of(context)
    val resumed = rememberResumeCount()
    val version = remember(resumed) { BuildInfo.findInstalled(context, context.packageName)?.version ?: "?" }
    val sourceText = app.installSource.toText()
    Page(stringResource(R.string.settings_version), nav) {
        Gap(8.dp)
        Para(stringResource(sourceText.manual, version))
        QuietButton(stringResource(sourceText.openPage), { openUrl(context, app.installSource.receptorPage) }, edge = QuietEdge.START)
    }
}
