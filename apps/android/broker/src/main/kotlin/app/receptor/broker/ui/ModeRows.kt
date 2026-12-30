package app.receptor.broker.ui

import app.receptor.uikit.page.GroupScope
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import receptor.core.policy.AgentMode

@Composable
fun ModeRows(
    isSelected: (AgentMode) -> Boolean,
    onChoose: (AgentMode) -> Unit,
    accepts: (AgentMode) -> Boolean = { true },
    after: GroupScope.() -> Unit = {},
) {
    val offered = listOfferedModes(accepts)
    var showsMore by rememberSaveable { mutableStateOf(offered.more.any(isSelected)) }
    val shown = if (showsMore) offered.shownFirst + offered.more else offered.shownFirst
    RadioGroup {
        shown.forEach { mode -> item { ModeRow(mode, isSelected, onChoose) } }
        if (!showsMore && offered.more.isNotEmpty()) {
            item {
                ListRow(
                    stringResource(R.string.mode_more),
                    subtitle = offered.more.joinToString(", ") { it.label },
                    onClick = { showsMore = true },
                )
            }
        }
        after()
    }
}

@Composable
fun ModeSections(
    isSelected: (AgentMode) -> Boolean,
    onChoose: (AgentMode) -> Unit,
    accepts: (AgentMode) -> Boolean = { true },
    hasCustom: Boolean = true,
    after: GroupScope.() -> Unit,
) {
    val offered = listOfferedModes(accepts)
    RadioGroup {
        offered.shownFirst.forEach { mode -> item { ModeRow(mode, isSelected, onChoose) } }
    }
    if (offered.more.isEmpty() && !hasCustom) return
    SectionLabel(stringResource(R.string.mode_more))
    RadioGroup {
        offered.more.forEach { mode -> item { ModeRow(mode, isSelected, onChoose) } }
        if (hasCustom) after()
    }
}

@Composable
private fun ModeRow(mode: AgentMode, isSelected: (AgentMode) -> Boolean, onChoose: (AgentMode) -> Unit) {
    val features = BrokerApp.of(LocalContext.current).features
    val requester = remember { BringIntoViewRequester() }
    val isChosen = isSelected(mode)
    var wasTapped by remember { mutableStateOf(false) }
    LaunchedEffect(isChosen, wasTapped) { if (isChosen && wasTapped) requester.bringIntoView() }
    Box(Modifier.bringIntoViewRequester(requester)) {
        RadioRow(mode.label, isChosen, onSelect = {
            wasTapped = true
            onChoose(mode)
        }, subtitle = features.toSubtitle(mode))
    }
}

private class OfferedModes(val shownFirst: List<AgentMode>, val more: List<AgentMode>)

@Composable
private fun listOfferedModes(accepts: (AgentMode) -> Boolean): OfferedModes {
    val features = BrokerApp.of(LocalContext.current).features
    return OfferedModes(features.listOffered(AgentMode.SHOWN_FIRST).filter(accepts), features.listOffered(AgentMode.MORE).filter(accepts))
}
