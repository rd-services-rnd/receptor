package app.receptor.broker.ui.screens.files

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.countedStringResource
import app.receptor.broker.ui.getCountedString
import app.receptor.broker.ui.rememberFingerprint
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import receptor.core.auth.Connection
import receptor.core.shared.SharedFiles
import receptor.core.shared.SharedItem

@Composable
internal fun SharedFilesSections(app: BrokerApp, nav: Nav, tick: Long, resumed: Int) {
    val shared = remember(tick, resumed) { app.sharedFiles.owner.get() }
    val agents = remember(tick, resumed) { app.auth.connections() }
    val hasRoom = shared.freePicks > 0
    PhotosSection(app, nav, shared, hasRoom)
    PhotoSearchSection(app, tick, resumed)
    ItemsSection(app, nav, shared, agents, hasRoom)
    if (!hasRoom) Para(stringResource(R.string.files_full), quiet = true, top = Dimens.labelGap)
}

@Composable
private fun PhotosSection(app: BrokerApp, nav: Nav, shared: SharedFiles, hasRoom: Boolean) {
    val context = LocalContext.current
    val fp = rememberFingerprint()
    val picker = rememberPhotoPicker(app) { photos ->
        fp.ask(
            context.resources.getCountedString(R.string.files_share_photos_ask_one, R.string.files_share_photos_ask_other, photos.size, photos.size),
            onGivenUp = { app.sharedFiles.owner.forget(photos.map { it.uri }.toSet()) },
        ) {
            app.sharedFiles.owner.addPhotos(photos)
        }
    }
    SectionLabel(stringResource(R.string.files_photos))
    Group {
        if (shared.photos.isNotEmpty()) {
            item {
                ListRow(
                    countedStringResource(R.string.files_photo_count_one, R.string.files_photo_count_other, shared.photos.size, shared.photos.size),
                    subtitle = stringResource(R.string.files_photos_reach),
                    icon = Glyphs.photo,
                    onClick = { nav.push(Route.SharedPhotos) },
                )
            }
        }
        item { ListRow(stringResource(R.string.files_add_photos), icon = Glyphs.plus, enabled = hasRoom, onClick = picker.pick) }
    }
    PickFailure(picker.outcome)
}

@Composable
private fun ItemsSection(app: BrokerApp, nav: Nav, shared: SharedFiles, agents: List<Connection>, hasRoom: Boolean) {
    val picker = rememberItemPicker(app) { picked ->
        app.sharedFiles.owner.addItem(picked)?.let { nav.push(Route.SharedItem(it.id)) }
    }
    SectionLabel(stringResource(R.string.files_items))
    Group {
        shared.items.forEach { shownItem ->
            item {
                ListRow(
                    shownItem.name,
                    subtitle = listAgentNames(shownItem, agents).ifEmpty { listOf(stringResource(R.string.files_not_shared)) }.joinToString(", "),
                    icon = shownItem.toIcon(),
                    onClick = { nav.push(Route.SharedItem(shownItem.id)) },
                )
            }
        }
        item { ListRow(stringResource(R.string.files_add_folder), icon = Glyphs.plus, enabled = hasRoom, onClick = picker.pickFolder) }
        item { ListRow(stringResource(R.string.files_add_file), icon = Glyphs.plus, enabled = hasRoom, onClick = picker.pickFile) }
    }
    PickFailure(picker.outcome)
}

@Composable
internal fun PickFailure(outcome: PickOutcome) {
    if (outcome.hasFailed) StatusLine(stringResource(R.string.files_not_opened), Tone.Danger, Modifier.padding(top = Dimens.labelGap))
}

private fun listAgentNames(item: SharedItem, agents: List<Connection>): List<String> = agents.filter { item.isSharedWith(it.id) }.map { it.name }

private fun SharedItem.toIcon(): Int = if (isFolder) R.drawable.ic_folder else Glyphs.file
