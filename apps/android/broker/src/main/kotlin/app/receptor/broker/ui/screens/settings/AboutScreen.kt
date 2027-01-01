package app.receptor.broker.ui.screens.settings

import app.receptor.uikit.page.Card
import app.receptor.uikit.page.FieldList
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.broker.ui.*
import app.receptor.broker.BuildConfig
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.phone.BuildInfo

@Composable
fun AboutScreen(nav: Nav, tick: Long) {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val receptorBuild = remember(tick, resumed) { BuildInfo.findInstalled(context, context.packageName) }
    val shellBuild = remember(tick, resumed) { BuildInfo.findInstalled(context, BrokerApp.FRONT_SHELL_PACKAGE) }
    Page(stringResource(R.string.settings_about), nav) {
        Gap(Dimens.labelGap)
        AccountLinks(AccountLink.entries)

        SectionLabel(stringResource(R.string.settings_version))
        Card {
            FieldList(
                listOfNotNull(
                    stringResource(R.string.settings_receptor) to (receptorBuild?.let { stringResource(R.string.settings_version_code, it.version, it.code) } ?: "?"),
                    shellBuild?.let {
                        stringResource(R.string.settings_shell) to stringResource(R.string.settings_version_code, it.version, it.code)
                    },
                    stringResource(R.string.settings_commit) to (receptorBuild?.commit ?: "local"),
                    stringResource(R.string.settings_android) to stringResource(R.string.settings_android_version, Build.VERSION.RELEASE, Build.VERSION.SDK_INT),
                ),
            )
        }
        Gap(12.dp)
        Group {
            item { ListRow(stringResource(R.string.settings_source_code)) { openUrl(context, BuildConfig.PROJECT_URL) } }
        }
    }
}
