package app.receptor.broker.ui.screens.abilities

import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.FieldList
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.theme.Glyphs
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.health.HealthRecordTypes
import app.receptor.broker.R
import app.receptor.broker.ui.*
import receptor.core.abilities.GrantKind
import receptor.core.abilities.HealthChoice
import app.receptor.broker.ui.screens.openAccess

@Composable
internal fun HealthSection(facts: GrantFacts, on: Boolean, asker: PermissionAsker, chooseInHealthConnect: () -> Unit) {
    val context = LocalContext.current
    val chosen = facts.health.chosen
    val extra = HealthChoice.listExtra(chosen, facts.health.held)
    val extraKinds = extra.mapNotNull(HealthRecordTypes::findNounByPermission).distinct()

    Gap(16.dp)
    TonalButton(stringResource(R.string.abilities_health_choose), chooseInHealthConnect, Modifier.fillMaxWidth())
    if (chosen.isNotEmpty()) {
        val reads = chosen.filter { it.substringAfterLast('.').startsWith("READ_") }.mapNotNull(HealthRecordTypes::findNounByPermission)
        val writes = chosen.filter { it.substringAfterLast('.').startsWith("WRITE_") }.mapNotNull(HealthRecordTypes::findNounByPermission)
        SectionLabel(stringResource(R.string.abilities_health_what_you_chose))
        Card {
            FieldList(listOfNotNull(
                (stringResource(R.string.abilities_reads) to reads.joinToString(", ").replaceFirstChar { it.uppercase() }).takeIf { reads.isNotEmpty() },
                (stringResource(R.string.abilities_writes) to writes.joinToString(", ").replaceFirstChar { it.uppercase() }).takeIf { writes.isNotEmpty() },
            ))
        }
    }
    if (extraKinds.isNotEmpty() && on) {
        Gap(12.dp)
        Banner(
            stringResource(R.string.abilities_health_more, extraKinds.joinToString(", ")),
            icon = Glyphs.warning,
            actions = listOf(
                BannerAction(stringResource(R.string.abilities_health_use_it_too)) { asker.askToUseHealthTypes(extra) },
                BannerAction(stringResource(R.string.abilities_health_remove_it)) { openAccess(context, GrantKind.HEALTH_CONNECT) },
            ),
        )
    }
    Gap(12.dp)
}
