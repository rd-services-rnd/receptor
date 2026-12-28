package app.receptor.broker.gallery

import app.receptor.uikit.control.MenuChip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.receptor.uikit.page.BarAction
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.page.Card
import app.receptor.uikit.control.Chip
import app.receptor.uikit.control.DestructiveButton
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.page.CheckRow
import app.receptor.uikit.page.FieldList
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.page.Group
import app.receptor.broker.ui.HomeTopBar
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.control.LocalArmFrom
import app.receptor.broker.ui.Mark
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Para
import app.receptor.uikit.control.Pill
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.uikit.control.ReceptorSwitch
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.RequestTopBar
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.control.TextLine
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Tone
import app.receptor.uikit.page.PageTitle
import app.receptor.uikit.page.TopBar
import app.receptor.uikit.page.rememberTitleCollapse
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.theme.tabular
import kotlinx.coroutines.awaitCancellation

internal const val LONG_TEXT = "A longer line that has to wrap on a phone, so the picture shows how the text flows."

internal fun listKitPages(): List<GalleryPage> = listOf(
    GalleryPage("kit-theme") { ThemeParts() },
    GalleryPage("kit-icons") { IconParts() },
    GalleryPage("kit-bars") { BarParts() },
    GalleryPage("kit-buttons") { ButtonParts() },
    GalleryPage("kit-buttons-arming") { ArmingParts() },
    GalleryPage("kit-rows") { RowParts() },
    GalleryPage("kit-choices") { ChoiceParts() },
    GalleryPage("kit-fields") { FieldParts() },
)

@Composable
internal fun Board(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().background(ReceptorTheme.colors.bg).statusBarsPadding().padding(Dimens.margin),
        verticalArrangement = Arrangement.spacedBy(Dimens.itemGap),
        content = content,
    )
}

@Composable
private fun ThemeParts() = Board {
    val c = ReceptorTheme.colors
    val t = ReceptorTheme.type
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.unit), verticalArrangement = Arrangement.spacedBy(Dimens.unit)) {
        listOf(c.bg, c.surface, c.bar, c.sheet, c.divider, c.edge, c.tonal, c.onTonal, c.chosen, c.onChosen, c.text, c.text2, c.accent, c.ok, c.ask, c.askBg, c.danger, c.dangerBg)
            .forEach { Box(Modifier.size(Dimens.touch).background(it)) }
    }
    listOf("State" to t.state, "Title" to t.title, "Body" to t.body, "Body medium" to t.bodyMedium, "Small" to t.small,
        "Small medium" to t.smallMedium, "Mono" to t.mono, "Tabular 0123456789" to t.body.tabular())
        .forEach { (name, style) -> Text(name, style = style, color = c.text) }
    Card { Text(LONG_TEXT, style = t.body, color = c.text) }
    Para(LONG_TEXT)
    Para(LONG_TEXT, quiet = true)
}

@Composable
private fun IconParts() = Board {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.itemGap), verticalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
        with(Glyphs) {
            listOf(eye, hand, upRight, question, barred, prompt, person, fingerprint, warning, tick, dropDown, back, copy, share, edit, settings, plus, more, mark, home, homeFilled, switch, switchFilled, history, historyBold)
        }.forEach { Icon(it) }
        Icon(Glyphs.warning, tint = ReceptorTheme.colors.ask, size = 48.dp)
        Mark()
        Mark(size = 48.dp)
    }
}

@Composable
private fun BarParts() = Board {
    val edit = BarAction(Glyphs.edit, "Edit") {}
    val clear = BarAction(label = "Clear") {}
    PageTitle("Page", onUp = {}, rememberTitleCollapse(), scrolled = false, action = edit)
    PageTitle("A page title that is too long to fit across one line", onUp = {}, rememberTitleCollapse(), scrolled = false, action = clear)
    PageTitle("Page without an up arrow", onUp = null, rememberTitleCollapse(), scrolled = false, action = edit)
    TopBar("Page", onUp = {})
    TopBar("Page with an icon", onUp = {}, action = edit)
    TopBar("Page with a word", onUp = {}, action = clear, scrolled = true)
    TopBar("A page title that is too long to fit across one line", onUp = null)
    HomeTopBar(onSettings = {})
    RequestTopBar(position = "1 of 2")
    SectionLabel("Section")
    SectionLabel("Section with an action", action = "See all", onAction = {})
}

@Composable
private fun ButtonParts() = Board {
    ButtonStack {
        FilledButton("Filled", {}, Modifier.fillMaxWidth())
        FilledButton("Filled with an icon", {}, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint)
        FilledButton("Filled, disabled", {}, Modifier.fillMaxWidth(), enabled = false)
        TonalButton("Tonal", {}, Modifier.fillMaxWidth())
        TonalButton("Tonal, disabled", {}, Modifier.fillMaxWidth(), enabled = false)
        OutlinedButton("Outlined", {}, Modifier.fillMaxWidth())
        OutlinedButton("Outlined, disabled", {}, Modifier.fillMaxWidth(), enabled = false)
        DestructiveButton("Destructive", {}, Modifier.fillMaxWidth())
        DestructiveButton("Destructive, disabled", {}, Modifier.fillMaxWidth(), enabled = false)
        FilledButton(LONG_TEXT, {}, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint)
    }
    TonalButton("Only as wide as its words", {})
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.stackGap)) {
        Pill("Pill", {})
        Pill("Filled pill", {}, isFilled = true)
        Pill("Disabled", {}, enabled = false)
    }
    QuietButton("Quiet", {})
    QuietButton("Quiet, disabled", {}, enabled = false)
}

@Composable
private fun ArmingParts() = Board {
    CompositionLocalProvider(LocalArmFrom provides { awaitCancellation() }) {
        ButtonStack {
            FilledButton("Approve with fingerprint", {}, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint, arming = true, armKey = "gallery")
            TonalButton("42", {}, Modifier.fillMaxWidth(), arming = true, armKey = "gallery")
            OutlinedButton("Don’t allow", {}, Modifier.fillMaxWidth(), arming = true, armKey = "gallery")
        }
    }
}

@Composable
private fun RowParts() = Board {
    Group {
        item { ListRow("Title only") }
        item { ListRow("Opens a page", subtitle = "And a second line", onClick = {}) }
        item { ListRow("With an icon", subtitle = LONG_TEXT, icon = Glyphs.eye, onClick = {}) }
        item { ListRow("One line below", subtitle = LONG_TEXT, singleLineSubtitle = true, onClick = {}) }
        item { ListRow("Copy", trailing = Trailing.Copy, onClick = {}) }
        item { ListRow("Done", trailing = Trailing.Tick) }
        item { ListRow("Pill", trailing = Trailing.Pill("Allow") {}) }
        item { ListRow("Disabled", subtitle = "Off on this phone", enabled = false, onClick = {}) }
    }
    Group {
        item { ListRow("Switch on", trailing = Trailing.Switch(true) {}) }
        item { ListRow("Switch off", subtitle = "Second line", trailing = Trailing.Switch(false) {}) }
        item { ListRow("Switch, disabled", trailing = Trailing.Switch(true, enabled = false) {}) }
        item { ListRow("Switch beside a link", trailing = Trailing.Switch(true) {}, onClick = {}) }
        item { ListRow("Fine", status = Tone.Ok) }
        item { ListRow("Needs attention", status = Tone.Ask) }
        item { ListRow("Problem", status = Tone.Danger, trailing = Trailing.Pill("Fix", isFilled = true) {}) }
    }
    Group {
        item { ListRow("With a value", icon = Glyphs.person, value = "Value", onClick = {}) }
        item { ListRow("Edit", subtitle = LONG_TEXT, trailing = Trailing.Edit, onClick = {}) }
    }
}

@Composable
private fun ChoiceParts() = Board {
    RadioGroup {
        item { RadioRow("Chosen", true, onSelect = {}, subtitle = LONG_TEXT) }
        item { RadioRow("Not chosen", false, onSelect = {}) }
        item { RadioRow("Can’t be chosen", false, onSelect = null) }
    }
    Group {
        item { CheckRow("Not ticked", false, {}) }
        item { CheckRow("Ticked", true, {}, subtitle = LONG_TEXT) }
        item { CheckRow("Ticked beside another", true, {}) }
        item { CheckRow("Not ticked", false, {}) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
        ReceptorSwitch(true, {})
        ReceptorSwitch(false, {})
        ReceptorSwitch(true, {}, enabled = false)
        ReceptorSwitch(false, {}, enabled = false)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.stackGap), verticalArrangement = Arrangement.spacedBy(Dimens.unit)) {
        Chip("Chosen", true, {})
        Chip("Not chosen", false, {})
        MenuChip("Menu", false, {})
        MenuChip("Chosen menu", true, {})
    }
}

@Composable
private fun FieldParts() = Board {
    TextLine("", {}, "Empty")
    TextLine("Filled in", {}, "Label")
    TextLine("mono.example.com", {}, "Mono", mono = true)
    FieldList(listOf("To" to "Sam Example", "Message" to LONG_TEXT))
    Gap()
    FieldList(listOf("A label far too long for its column" to "Stacked", "To" to "Sam Example"))
}
