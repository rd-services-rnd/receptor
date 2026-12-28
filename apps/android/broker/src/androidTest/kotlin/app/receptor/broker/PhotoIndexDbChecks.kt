package app.receptor.broker

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import app.receptor.broker.shared.PhotoIndexDb
import receptor.core.shared.IndexedPhoto
import receptor.core.shared.PhotoLabel
import receptor.core.shared.PhotoSearchSwitch
import java.io.File

object PhotoIndexDbChecks {
    private val photo = IndexedPhoto(
        id = "photo",
        uri = "content://example/photo",
        sizeBytes = 4_500_000_000L,
        modifiedMs = 1_700_000_000_123L,
        takenAtMs = 1_600_000_000_456L,
        width = 640,
        height = 480,
        labels = listOf(PhotoLabel("Red fox", 0.875f), PhotoLabel("Animal", 0.75f)),
        labellerVersion = 2,
        recognizedText = "Café\n東京",
        textVersion = 3,
        contentHash = "abc123",
    )

    fun verify(context: Context) {
        val dir = File(context.cacheDir, "photo-index-db-check")
        val file = File(dir, "index.db")
        try {
            check(dir.deleteRecursively())
            verifyRowsAndSwitches(dir)
            verifyDeletedTextIsErased(dir)
            check(dir.mkdirs())
            SQLiteDatabase.openOrCreateDatabase(file, null).use { it.version = 99 }
            verifyRecovery(dir)
            check(dir.mkdirs())
            file.writeText("not a sqlite file")
            verifyRecovery(dir)
        } finally {
            check(dir.deleteRecursively())
        }
    }

    private fun verifyRowsAndSwitches(dir: File) {
        val db = PhotoIndexDb(dir)
        try {
            check(db.sizeBytes() == 0L)
            check(db.listRows().isEmpty())
            check(db.sizeBytes() > 0L)
            val missing = photo.copy(
                id = "missing", uri = "content://example/missing",
                sizeBytes = null, modifiedMs = null, takenAtMs = null,
                labels = null, labellerVersion = 0, recognizedText = null, textVersion = 0,
                folderItemId = "folder", isUnreadable = true, contentHash = null,
            )
            val empty = photo.copy(id = "empty", uri = "content://example/empty", labels = emptyList(), recognizedText = "")
            val rows = listOf(photo, missing, empty)
            rows.forEach(db::saveRow)
            rows.forEach { check(db.findRow(it.id) == it) }
            check(db.listRows() == rows.associateBy { it.id })
            db.deleteIds(setOf(missing.id, empty.id))
            check(db.findRow(missing.id) == null)
            check(db.listRows() == mapOf(photo.id to photo))
            db.clearSwitchData(PhotoSearchSwitch.SUBJECT, otherSwitchOn = true)
            check(db.findRow(photo.id) == photo.copy(labels = null, labellerVersion = 0))
            db.clearSwitchData(PhotoSearchSwitch.TEXT, otherSwitchOn = false)
            check(db.sizeBytes() == 0L)
            check(!dir.exists())
        } finally {
            db.clearAll()
        }
    }

    private fun verifyDeletedTextIsErased(dir: File) {
        val db = PhotoIndexDb(dir)
        val words = "erasedwordsfromaphoto"
        val getStored = { File(dir, "index.db").readBytes().decodeToString() }
        try {
            db.saveRow(photo.copy(recognizedText = words))
            check(words in getStored())
            db.saveRow(photo)
            check(words !in getStored())
            db.saveRow(photo.copy(id = "second", recognizedText = words))
            check(words in getStored())
            db.deleteIds(setOf("second"))
            check(words !in getStored())
        } finally {
            db.clearAll()
        }
    }

    private fun verifyRecovery(dir: File) {
        val marker = File(dir, "before-rebuild")
        check(marker.createNewFile())
        val db = PhotoIndexDb(dir)
        try {
            check(db.listRows().isEmpty())
            check(!marker.exists())
            db.saveRow(photo)
            check(db.findRow(photo.id) == photo)
            check(db.sizeBytes() > 0L)
        } finally {
            db.clearAll()
        }
        check(db.sizeBytes() == 0L)
        check(!dir.exists())
    }
}
