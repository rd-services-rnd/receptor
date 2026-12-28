package app.receptor.broker.ui.screens.activity

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.activity.items.ActivityItemLook
import app.receptor.broker.activity.items.ActivityItemOpening
import app.receptor.broker.activity.items.ActivityItemReading
import app.receptor.broker.activity.items.OpenResult
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Spinner
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.abilities.AbilityId

@Composable
internal fun ActivityItemGroup(look: ActivityItemLook, count: Int, row: @Composable (Int) -> Unit) {
    SectionLabel(stringResource(toTitle(look, isMany = count > 1)))
    Group { repeat(count) { index -> item { row(index) } } }
}

@Composable
internal fun ActivityItemRow(
    reading: ActivityItemReading?,
    problem: OpenResult?,
    onOpen: (ActivityItemOpening) -> Unit,
    findAccessAction: (AbilityId) -> Pair<String, () -> Unit>,
) = when (reading) {
    null -> ListRow("", leading = { Spinner() })
    is ActivityItemReading.Found -> FoundRow(reading, problem, onOpen)
    is ActivityItemReading.Missing -> NamedRow(reading.look, reading.name, R.string.activity_item_missing)
    is ActivityItemReading.NotShared -> NamedRow(reading.look, reading.name, R.string.activity_item_not_shared)
    is ActivityItemReading.Unreadable -> NamedRow(reading.look, reading.name, R.string.activity_item_unreadable)
    is ActivityItemReading.AccessOff -> {
        val (label, run) = findAccessAction(reading.ability)
        ListRow(stringResource(toAccessOffText(reading.look)), icon = toGlyph(reading.look), trailing = Trailing.Pill(label, onClick = run))
    }
}

@Composable
private fun FoundRow(found: ActivityItemReading.Found, problem: OpenResult?, onOpen: (ActivityItemOpening) -> Unit) {
    val open = found.opening?.let { opening -> { onOpen(opening) } }
    val note = when (problem) {
        OpenResult.NO_APP -> stringResource(R.string.activity_item_no_app)
        OpenResult.UNREADABLE -> stringResource(R.string.activity_item_unreadable)
        OpenResult.OPENED, null -> if (found.isChanged) stringResource(R.string.activity_item_changed) else null
    }
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.rowGap)) {
        found.picture?.let { ItemPicture(it, found.title, open) }
        ListRow(
            found.title,
            subtitle = listOfNotNull(found.detail.ifEmpty { null }, note).joinToString("\n").ifEmpty { null },
            icon = toGlyph(found.look),
            trailing = open?.let { Trailing.Outside },
            onClick = open,
        )
    }
}

@Composable
private fun ItemPicture(picture: Bitmap, title: String, onClick: (() -> Unit)?) = Image(
    picture.asImageBitmap(),
    contentDescription = title,
    contentScale = ContentScale.Fit,
    modifier = Modifier.fillMaxWidth().heightIn(max = Dimens.itemPicture).clip(ReceptorShapes.group).background(ReceptorTheme.colors.surface)
        .clickable(enabled = onClick != null) { onClick?.invoke() },
)

@Composable
private fun NamedRow(look: ActivityItemLook, name: String?, @StringRes note: Int) {
    val text = stringResource(note)
    ListRow(name ?: text, subtitle = text.takeIf { name != null }, icon = toGlyph(look))
}

private fun toGlyph(look: ActivityItemLook): Int = when (look) {
    ActivityItemLook.FILE -> Glyphs.file
    ActivityItemLook.PHOTO, ActivityItemLook.VIDEO -> Glyphs.photo
    ActivityItemLook.CONTACT -> Glyphs.person
    ActivityItemLook.EVENT -> Glyphs.calendar
}

@StringRes
private fun toAccessOffText(look: ActivityItemLook): Int =
    if (look == ActivityItemLook.EVENT) R.string.activity_item_calendar_off else R.string.activity_item_contacts_off

@StringRes
private fun toTitle(look: ActivityItemLook, isMany: Boolean): Int = when (look) {
    ActivityItemLook.FILE -> if (isMany) R.string.activity_item_files else R.string.activity_item_file
    ActivityItemLook.PHOTO -> if (isMany) R.string.activity_item_photos else R.string.activity_item_photo
    ActivityItemLook.VIDEO -> if (isMany) R.string.activity_item_videos else R.string.activity_item_video
    ActivityItemLook.CONTACT -> if (isMany) R.string.activity_item_contacts else R.string.activity_item_contact
    ActivityItemLook.EVENT -> if (isMany) R.string.activity_item_events else R.string.activity_item_event
}
