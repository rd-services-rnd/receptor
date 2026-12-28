package app.receptor.broker.ui.screens.files

import android.content.ContentResolver
import android.net.Uri
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.countedStringResource
import app.receptor.broker.ui.date
import app.receptor.uikit.control.DestructiveButton
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.PageListArea
import app.receptor.uikit.page.PageTitle
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.collapsesTitle
import app.receptor.uikit.page.pageColumn
import app.receptor.uikit.page.rememberTitleCollapse
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.shared.SharedPhoto

private const val THUMBNAIL_PX = 320

private sealed interface Thumbnail {
    data object Loading : Thumbnail
    data object Missing : Thumbnail
    data class Shown(val image: ImageBitmap) : Thumbnail
}

@Composable
internal fun SharedPhotosPage(app: BrokerApp, nav: Nav, tick: Long) {
    val resumed = rememberResumeCount()
    val photos = remember(tick, resumed) { app.sharedFiles.owner.get().photos.asReversed() }
    var chosenIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    val chosen = photos.filter { it.id in chosenIds }.map { it.id }.toSet()
    val collapse = rememberTitleCollapse()
    val grid = rememberLazyGridState()
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg).collapsesTitle(collapse)) {
        PageTitle(stringResource(R.string.files_photos), { nav.pop() }, collapse, scrolled = grid.canScrollBackward)
        PageListArea(Modifier.weight(1f)) { padding ->
            LazyVerticalGrid(
                GridCells.Adaptive(Dimens.photoMinWidth), Modifier.fillMaxSize(), grid, contentPadding = padding,
                horizontalArrangement = Arrangement.spacedBy(Dimens.unit), verticalArrangement = Arrangement.spacedBy(Dimens.unit),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (photos.isEmpty()) EmptyState(stringResource(R.string.files_removed))
                    else Para(stringResource(R.string.files_photos_choose), Modifier.padding(bottom = Dimens.labelGap), quiet = true)
                }
                items(photos, key = { it.id }) { photo ->
                    PhotoTile(photo, isChosen = photo.id in chosen) { isChosen ->
                        chosenIds = if (isChosen) chosenIds + photo.id else chosenIds - photo.id
                    }
                }
            }
        }
        if (chosen.isNotEmpty()) {
            DestructiveButton(
                countedStringResource(R.string.files_remove_photos_one, R.string.files_remove_photos_other, chosen.size, chosen.size),
                {
                    app.sharedFiles.owner.removePhotos(chosen)
                    chosenIds = emptyList()
                    if (chosen.size == photos.size) nav.pop()
                },
                Modifier.pageColumn().navigationBarsPadding().padding(horizontal = Dimens.margin, vertical = Dimens.itemGap).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PhotoTile(photo: SharedPhoto, isChosen: Boolean, onChange: (Boolean) -> Unit) {
    val colours = ReceptorTheme.colors
    val resolver = LocalContext.current.contentResolver
    val thumbnail by produceState<Thumbnail>(Thumbnail.Loading, photo.uri) { value = readThumbnail(resolver, photo.uri) }
    val label = photo.takenAtMs?.let { stringResource(R.string.files_photo_taken, date(it)) } ?: stringResource(R.string.files_photo_undated)
    Box(
        Modifier.aspectRatio(1f).clip(ReceptorShapes.code).background(colours.surface)
            .then(if (isChosen) Modifier.border(Dimens.unit, colours.accent, ReceptorShapes.code) else Modifier)
            .toggleable(isChosen, role = Role.Checkbox, onValueChange = onChange)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        when (val shown = thumbnail) {
            Thumbnail.Loading -> Unit
            Thumbnail.Missing -> Para(stringResource(R.string.files_photo_missing), Modifier.padding(Dimens.labelGap), quiet = true)
            is Thumbnail.Shown -> Image(shown.image, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (isChosen) {
            Box(Modifier.align(Alignment.TopEnd).padding(Dimens.labelGap).background(colours.accent, ReceptorShapes.full).padding(Dimens.unit)) {
                Icon(Glyphs.tick, tint = colours.bg)
            }
        }
    }
}

private suspend fun readThumbnail(resolver: ContentResolver, uri: String): Thumbnail = withContext(Dispatchers.IO) {
    BrokerLog.catchAndRecordFailure("Shared photo thumbnail reading failed") {
        resolver.loadThumbnail(Uri.parse(uri), Size(THUMBNAIL_PX, THUMBNAIL_PX), null)
    }.fold({ Thumbnail.Shown(it.asImageBitmap()) }, { Thumbnail.Missing })
}
