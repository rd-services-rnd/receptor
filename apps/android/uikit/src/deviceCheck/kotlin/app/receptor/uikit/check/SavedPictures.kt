package app.receptor.uikit.check

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.File

class SavedPictures(instrumentation: Instrumentation) {
    private val assets = instrumentation.context.assets
    private val folder = File(instrumentation.targetContext.filesDir, FOLDER).apply {
        deleteRecursively()
        check(mkdirs()) { "Could not make the pictures folder" }
        resolve(IMAGE_FILE).writeText(Build.FINGERPRINT + "\n")
    }

    val names: Set<String> = assets.list(FOLDER).orEmpty().filter { it.endsWith(EXTENSION) }.map { it.removeSuffix(EXTENSION) }.toSet()

    val isFromThisImage: Boolean
        get() = IMAGE_FILE in assets.list(FOLDER).orEmpty() &&
            assets.open("$FOLDER/$IMAGE_FILE").use { it.readBytes().decodeToString().trim() } == Build.FINGERPRINT

    fun find(name: String): Bitmap? = if (name !in names) null else assets.open("$FOLDER/$name$EXTENSION").use {
        checkNotNull(BitmapFactory.decodeStream(it)) { "The saved picture $name can't be read" }
    }

    fun saveNew(name: String, picture: Bitmap) = write("$name$EXTENSION", picture)

    fun saveDifference(name: String, difference: PictureDifference) = write("$name.difference$EXTENSION", difference.picture)

    private fun write(file: String, picture: Bitmap) = folder.resolve(file).outputStream().use {
        check(picture.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, COMPRESSION_EFFORT, it)) { "Could not save $file" }
    }

    companion object {
        private const val FOLDER = "pictures"
        private const val IMAGE_FILE = "emulator-image.txt"
        private const val EXTENSION = ".webp"
        private const val COMPRESSION_EFFORT = 100
    }
}
