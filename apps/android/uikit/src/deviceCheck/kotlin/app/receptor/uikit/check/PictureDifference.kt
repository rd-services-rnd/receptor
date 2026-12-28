package app.receptor.uikit.check

import android.graphics.Bitmap
import android.graphics.Color

class PictureDifference(val picture: Bitmap, private val summary: String) {
    override fun toString() = summary

    companion object {
        fun isSame(expected: Bitmap, actual: Bitmap): Boolean =
            expected.width == actual.width && expected.height == actual.height && expected.toPixels().contentEquals(actual.toPixels())

        fun find(expected: Bitmap, actual: Bitmap): PictureDifference? {
            if (expected.width != actual.width || expected.height != actual.height) {
                return PictureDifference(actual, "size is ${actual.width}x${actual.height}, not ${expected.width}x${expected.height}")
            }
            if (isSame(expected, actual)) return null
            val before = expected.toPixels()
            val after = actual.toPixels()
            val changed = before.indices.filter { before[it] != after[it] }
            val marks = IntArray(before.size) { Color.WHITE }
            changed.forEach { marks[it] = Color.RED }
            val first = changed.first()
            val picture = Bitmap.createBitmap(marks, actual.width, actual.height, Bitmap.Config.ARGB_8888)
            return PictureDifference(picture, "${changed.size} changed pixels, the first at ${first % actual.width},${first / actual.width}")
        }

        private fun Bitmap.toPixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    }
}
