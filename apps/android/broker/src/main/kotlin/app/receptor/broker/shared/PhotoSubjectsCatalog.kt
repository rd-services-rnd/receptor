package app.receptor.broker.shared

import android.content.res.AssetManager
import app.receptor.broker.BrokerLog

internal class PhotoSubjectsCatalog(private val assets: AssetManager) {
    private val subjects by lazy {
        BrokerLog.catchAndRecordFailure("Photo subjects could not be read") {
            assets.open("photo-subjects-mlkit.txt").bufferedReader().useLines { lines ->
                lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted().toList()
            }
        }.getOrNull().orEmpty()
    }

    fun listSubjects(): List<String> = subjects
}
