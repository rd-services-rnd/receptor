package app.receptor.broker.gallery

import app.receptor.uikit.page.WorkingRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.receptor.broker.ui.AppIcon
import app.receptor.uikit.page.Band
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.BannerTone
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.control.FilledButton
import app.receptor.broker.ui.LearnMore
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.Trailing
import app.receptor.broker.ui.screens.abilities.LockScreenPinRow
import app.receptor.broker.ui.screens.abilities.ScreenSetupRow
import receptor.core.modules.pin.LockScreenPin
import app.receptor.uikit.control.Pill
import app.receptor.uikit.page.ProgressBar
import app.receptor.uikit.page.QuoteBlock
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.page.Spinner
import app.receptor.broker.phone.CapturePanel
import app.receptor.broker.ui.StateHeader
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Step
import app.receptor.uikit.page.Steps
import app.receptor.uikit.page.Tone
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.SetupPart

internal fun listStatePages(): List<GalleryPage> = listOf(
    GalleryPage("kit-banners") { BannerParts() },
    GalleryPage("kit-states") { StateParts() },
    GalleryPage("kit-blocks") { BlockParts() },
    GalleryPage("kit-task-page") { TaskPageParts() },
    GalleryPage("kit-lock-screen-pin") { LockScreenPinParts() },
    GalleryPage("kit-capture") { Board { CapturePanel("Example Agent", isFront = true, secondsLeft = 3, onCancel = {}) } },
    GalleryPage("kit-screen-setup") { ScreenSetupParts() },
)

@Composable
private fun BannerParts() = Board {
    val actions = listOf(BannerAction("Fix") {}, BannerAction("Not now") {})
    BannerTone.entries.forEach { tone ->
        Banner("${tone.name} banner", tone = tone)
        Banner("${tone.name} banner with actions", text = LONG_TEXT, tone = tone, actions = actions)
    }
}

@Composable
private fun StateParts() = Board {
    StateHeader(on = true, line = "2 agents connected", switchLabel = "Agents", onToggle = {}, action = { Pill("Pause", {}) })
    StateHeader(on = false, line = LONG_TEXT, switchLabel = "Agents", onToggle = {})
    StateHeader(on = false, line = "Finish setting up", switchLabel = "Agents", onToggle = {}, switchEnabled = false)
    Tone.entries.forEach { StatusLine("${it.name} status", it) }
    EmptyState("Nothing here yet.")
    EmptyState(LONG_TEXT, action = "Add one", onAction = {})
    Spinner()
    WorkingRow("Working")
    ProgressBar({ 0f })
    ProgressBar({ 0.4f })
    ProgressBar({ 1f }, colour = ReceptorTheme.colors.ask)
}

@Composable
private fun BlockParts() = Board {
    Band("Work in an app")
    CodeBlock("receptor help\n$LONG_TEXT")
    QuoteBlock(LONG_TEXT)
    Steps(listOf(Step("Done step", done = true), Step("Next step", action = "Open", onAction = {}), Step(LONG_TEXT)))
    LearnMore(LONG_TEXT)
    AppIcon("app.receptor.broker")
}

@Composable
private fun LockScreenPinParts() = Board {
    Group {
        item { ListRow("Unlock with your PIN", subtitle = "Highest", trailing = Trailing.Switch(true) {}) }
        item { LockScreenPinRow(LockScreenPin.MISSING, couldNotOpen = false, {}, {}) }
        item { LockScreenPinRow(LockScreenPin.MISSING, couldNotOpen = true, {}, {}) }
        item { LockScreenPinRow(LockScreenPin.UNKNOWN, couldNotOpen = false, {}, {}) }
    }
}

@Composable
private fun ScreenSetupParts() = Board {
    Group {
        item { ListRow("On", subtitle = "Read screen and use apps", trailing = Trailing.Switch(true) {}) }
        item { ScreenSetupRow(couldNotOpen = false) {} }
        item { ScreenSetupRow(couldNotOpen = true) {} }
    }
}

@Composable
private fun TaskPageParts() = SetupPage(
    "Task page",
    progress = SetupPart.THIS_PHONE,
    onUp = {},
    buttons = {
        FilledButton("Continue", {}, Modifier.fillMaxWidth())
        OutlinedButton("Skip", {}, Modifier.fillMaxWidth())
    },
) { Para(LONG_TEXT) }
