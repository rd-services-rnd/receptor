package app.receptor.broker.ui.screens.settings

import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.FactList
import app.receptor.uikit.page.FieldList
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.broker.ui.*
import app.receptor.broker.BuildConfig
import android.os.Build
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.phone.BuildInfo

internal val ABOUT_DATA_LINES = listOf(
    R.string.settings_about_data_sent,
    R.string.settings_about_data_triggers,
    R.string.settings_about_data_shell,
    R.string.settings_about_data_recorded,
    R.string.settings_about_data_health,
    R.string.settings_about_data_control,
)

internal val HEALTH_LEAD_LINES = listOf(R.string.settings_about_intro, R.string.privacy_health_choice, R.string.privacy_health_use)

private fun lead(head: String, rest: String): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(head) }
    append(' ')
    append(rest)
}

@Composable
fun AboutScreen(nav: Nav, tick: Long) {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val receptorBuild = remember(tick, resumed) { BuildInfo.findInstalled(context, context.packageName) }
    val shellBuild = remember(tick, resumed) { BuildInfo.findInstalled(context, BrokerApp.FRONT_SHELL_PACKAGE) }
    Page(stringResource(R.string.settings_about), nav) {
        SectionLabel(stringResource(R.string.settings_about_data))
        Para(stringResource(R.string.settings_about_intro))
        Gap(12.dp)
        FactList(ABOUT_DATA_LINES.map { AnnotatedString(stringResource(it)) })
        Gap(12.dp)
        TonalButton(stringResource(R.string.settings_open_abilities), { nav.push(Route.Abilities) }, Modifier.fillMaxWidth())

        Gap(Dimens.section)
        AccountLinks(AccountLink.entries)

        SectionLabel(stringResource(R.string.settings_known_limits))
        FactList(
            listOf(
                lead(stringResource(R.string.settings_limit_taps_head), stringResource(R.string.settings_limit_taps)),
                lead(stringResource(R.string.settings_limit_words_head), stringResource(R.string.settings_limit_words)),
                lead(stringResource(R.string.settings_limit_codes_head), stringResource(R.string.settings_limit_codes)),
                lead(stringResource(R.string.settings_limit_storage_head), stringResource(R.string.settings_limit_storage)),
            ),
        )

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
        Para(stringResource(BrokerApp.of(context).installSource.toText().ifUpdateBreaks), top = 12.dp)
        Gap(12.dp)
        Group {
            item { ListRow(stringResource(R.string.settings_source_code)) { openUrl(context, BuildConfig.PROJECT_URL) } }
        }
    }
}
