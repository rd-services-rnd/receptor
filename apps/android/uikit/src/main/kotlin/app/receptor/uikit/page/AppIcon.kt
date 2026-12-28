package app.receptor.uikit.page

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import app.receptor.uikit.theme.Dimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure

private const val MAX_ICON_PX = 192

@Composable
fun AppIcon(packageName: String, recordFailure: FailureRecorder, size: Dp = Dimens.icon) = key(packageName) {
    val packages = LocalContext.current.packageManager
    val icon by produceState<ImageBitmap?>(null) {
        value = withContext(Dispatchers.IO) { findAppIcon(packages, packageName, recordFailure) }
    }
    Box(Modifier.size(size)) { icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) } }
}

private fun findAppIcon(packages: PackageManager, packageName: String, recordFailure: FailureRecorder): ImageBitmap =
    recordFailure.catchAndRecordFailure("Application icon reading failed") {
        drawIcon(packages.getApplicationIcon(packageName))
    }.getOrElse { drawIcon(packages.defaultActivityIcon) }

private fun drawIcon(icon: Drawable): ImageBitmap {
    val width = icon.intrinsicWidth.coerceIn(1, MAX_ICON_PX)
    val height = icon.intrinsicHeight.coerceIn(1, MAX_ICON_PX)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    icon.setBounds(0, 0, width, height)
    icon.draw(Canvas(bitmap))
    return bitmap.asImageBitmap()
}
