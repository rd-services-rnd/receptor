package app.receptor.broker.ui.screens.abilities

import app.receptor.uikit.page.Card
import app.receptor.uikit.page.FactList
import app.receptor.uikit.page.FieldList
import androidx.compose.ui.text.AnnotatedString
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.broker.ui.*

import receptor.core.policy.RiskLevel
import receptor.core.policy.RiskyAbilityId
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.R
import app.receptor.broker.BrokerApp
import app.receptor.broker.modules.InstalledModule
import app.receptor.broker.risk.Risks
import receptor.core.policy.ModeText

@Composable
fun NeverAllowedScreen(app: BrokerApp, nav: Nav, tick: Long) {
    val offered = remember(tick) { Risks.listOffered(app) }
    val byModule = remember(tick) {
        app.modules.listInstalled().map { it to it.listRiskTitles() }.filter { it.second.isNotEmpty() }
    }
    val fromModules = remember(byModule) { byModule.flatMapTo(mutableSetOf()) { it.second.keys } }
    val pins = rememberSavedPins(app, tick, rememberResumeCount())
    val level = remember(tick, pins) { pins?.let { Risks.level(app, it) } }
    Page(stringResource(R.string.abilities_risky), nav) {
        Gap(8.dp)
        Para(stringResource(R.string.abilities_risky_intro))
        level?.let { Para(ModeText.toRiskLine(it), quiet = it == RiskLevel.STANDARD, top = 12.dp) }
        Gap(12.dp)
        RiskSwitchRows(app, offered.filter { it.ability !in fromModules }, emptyList())
        byModule.forEach { (module, titles) ->
            ModuleRiskRows(app, module, titles, offered.filter { it.ability in titles }) { nav.push(Route.Module(module.candidate.packageName)) }
        }
        SectionLabel(stringResource(R.string.abilities_risk_levels))
        Card {
            FieldList(RiskLevel.entries.map { it.word to it.meaning })
        }
        Para(stringResource(R.string.abilities_risk_level_note), quiet = true, top = 8.dp)
        SectionLabel(stringResource(R.string.abilities_never_possible))
        FactList(Risks.IMPOSSIBLE.map { AnnotatedString(stringResource(it)) })
    }
}

@Composable
private fun ModuleRiskRows(app: BrokerApp, module: InstalledModule, titles: Map<RiskyAbilityId, String>, offered: List<Risks.Switch>, onOpen: () -> Unit) {
    SectionLabel(module.candidate.pkg.label)
    Group {
        offered.forEach { risk ->
            item {
                ListRow(
                    titles[risk.ability] ?: risk.title,
                    subtitle = stringResource(R.string.abilities_risk_only, risk.level.word),
                    value = stringResource(if (Risks.isSwitchedOn(app, risk)) R.string.common_on else R.string.common_off),
                    onClick = onOpen,
                )
            }
        }
    }
}
