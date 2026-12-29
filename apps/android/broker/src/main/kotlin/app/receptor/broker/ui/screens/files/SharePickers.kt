package app.receptor.broker.ui.screens.files

import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.shared.PickedItem
import receptor.core.shared.SharedPhoto

private val ANY_FILE = arrayOf("*/*")

internal class PickOutcome {
    var hasFailed by mutableStateOf(false)

    fun <I> launch(launcher: ActivityResultLauncher<I>, input: I) {
        hasFailed = BrokerLog.catchAndRecordFailure("Android's file picker could not open") { launcher.launch(input) }.isFailure
    }
}

internal class ItemPicker(val outcome: PickOutcome, val pickFolder: () -> Unit, val pickFile: () -> Unit)

internal class PhotoPicker(val outcome: PickOutcome, val pick: () -> Unit)

@Composable
internal fun rememberItemPicker(app: BrokerApp, startFolder: Uri? = null, onPicked: (PickedItem) -> Unit): ItemPicker {
    val outcome = remember { PickOutcome() }
    val scope = rememberCoroutineScope()
    fun read(uri: Uri?, isFolder: Boolean) {
        if (uri == null) return
        scope.launch {
            val item = withContext(Dispatchers.IO) { app.sharedFiles.owner.findPicked(uri, isFolder) }
            outcome.hasFailed = item == null
            item?.let(onPicked)
        }
    }
    val folders = rememberLauncherForActivityResult(OpenDocumentTree()) { read(it, isFolder = true) }
    val files = rememberLauncherForActivityResult(OpenDocument()) { read(it, isFolder = false) }
    return ItemPicker(outcome, { outcome.launch(folders, startFolder) }, { outcome.launch(files, ANY_FILE) })
}

@Composable
internal fun rememberPhotoPicker(app: BrokerApp, onPicked: (List<SharedPhoto>) -> Unit): PhotoPicker {
    val outcome = remember { PickOutcome() }
    val scope = rememberCoroutineScope()
    val photos = rememberLauncherForActivityResult(PickMultipleVisualMedia(MediaStore.getPickImagesMaxLimit())) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) { app.sharedFiles.owner.listPickedPhotos(uris) }
            outcome.hasFailed = picked.size < uris.size
            if (picked.isNotEmpty()) onPicked(picked)
        }
    }
    return PhotoPicker(outcome) { outcome.launch(photos, PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
}
