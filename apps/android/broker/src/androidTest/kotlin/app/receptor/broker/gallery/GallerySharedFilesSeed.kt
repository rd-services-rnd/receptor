package app.receptor.broker.gallery

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.provider.MediaStore.Images
import app.receptor.broker.BrokerApp
import receptor.core.prefs.StoredKey
import receptor.core.shared.FileRequest
import receptor.core.shared.RequestWords
import receptor.core.shared.SharedFiles
import receptor.core.shared.SharedItem
import receptor.core.shared.SharedPhoto

object GallerySharedFilesSeed {
    private const val PHOTO_PX = 320
    private const val PHOTO_NAME = "receptor-gallery-"
    private val skies = listOf(0xFF355C7D to 0xFFF8B195, 0xFF2A5D4E to 0xFFE8D9A0, 0xFF5B4B8A to 0xFFF3A6A0, 0xFF1F4E79 to 0xFFBFD7EA)

    fun save(app: BrokerApp) {
        val request = FileRequest.build(GallerySharedFiles.REQUEST, GalleryAgents.SIGNED_IN, RequestWords.parse("this year's invoices"), app.clock.now())
        val shared = SharedFiles(
            photos = savePhotos(app),
            items = listOf(
                SharedItem(GallerySharedFiles.FOLDER, "Invoices", isFolder = true, "content://gallery/invoices", listOf(GalleryAgents.SIGNED_IN)),
                SharedItem("gallery-file", "Packing list.txt", isFolder = false, "content://gallery/packing", emptyList()),
            ),
            requests = listOf(request),
        )
        app.db.save(StoredKey.Fixed.SHARED_FILES, shared.toStored())
    }

    private fun savePhotos(app: BrokerApp): List<SharedPhoto> {
        val images = Images.Media.EXTERNAL_CONTENT_URI
        app.contentResolver.delete(images, "${Images.Media.DISPLAY_NAME} LIKE ?", arrayOf("$PHOTO_NAME%"))
        return skies.mapIndexed { number, (top, bottom) ->
            val uri = checkNotNull(app.contentResolver.insert(images, ContentValues().apply {
                put(Images.Media.DISPLAY_NAME, "$PHOTO_NAME$number.png")
                put(Images.Media.MIME_TYPE, "image/png")
            }))
            checkNotNull(app.contentResolver.openOutputStream(uri)).use { drawSky(top.toInt(), bottom.toInt()).compress(Bitmap.CompressFormat.PNG, 100, it) }
            SharedPhoto("gallery-photo-$number", uri.toString(), PHOTO_PX, PHOTO_PX)
        }
    }

    private fun drawSky(top: Int, bottom: Int): Bitmap {
        val picture = Bitmap.createBitmap(PHOTO_PX, PHOTO_PX, Bitmap.Config.ARGB_8888)
        val size = PHOTO_PX.toFloat()
        Canvas(picture).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, size, top, bottom, Shader.TileMode.CLAMP) })
        return picture
    }
}
