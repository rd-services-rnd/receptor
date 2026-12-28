package app.receptor.module.pin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.res.stringResource
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.uikit.page.SectionLabel

@Composable
internal fun WhenAgentNeedsIt(ask: MutableState<Boolean>, enabled: Boolean) {
    fun select(value: Boolean): (() -> Unit)? = if (enabled) { { ask.value = value } } else null
    SectionLabel(stringResource(R.string.when_agent_needs_it))
    RadioGroup {
        item { RadioRow(stringResource(R.string.ask_to_use), ask.value, select(true), stringResource(R.string.ask_to_use_detail)) }
        item { RadioRow(stringResource(R.string.allow_any_time), !ask.value, select(false), stringResource(R.string.allow_any_time_detail)) }
    }
}
