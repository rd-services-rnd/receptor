package app.receptor.broker.shared

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import receptor.core.shared.IndexedPhoto
import receptor.core.shared.PhotoIndexDeletion
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSearchSwitch
import java.util.concurrent.atomic.AtomicInteger

internal class PhotoIndexCleanup(
    private val storage: PhotoIndexStorage,
    private val analyzer: PhotoAnalyzer,
    private val readSettings: () -> PhotoSearchSettings,
    private val getPendingDeletion: () -> PhotoIndexDeletion,
    private val clearPendingDeletion: (PhotoIndexDeletion) -> Unit,
    private val recordFailure: (String) -> Unit,
    private val onIndexChanged: () -> Unit,
) {
    val writeMutex = Mutex()
    val generation = AtomicInteger(0)

    suspend fun attemptDeletion(action: suspend () -> Boolean): Boolean = try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        recordFailure("Photo index deletion failed")
        false
    }

    suspend fun flushPendingDeletion(): Boolean {
        var cleared = false
        val success = attemptDeletion {
            writeMutex.withLock {
                while (true) {
                    val pending = getPendingDeletion()
                    if (!pending.isPending) break
                    generation.incrementAndGet()
                    when {
                        pending == PhotoIndexDeletion.ALL || !readSettings().isAnyOn -> storage.clearAll()
                        pending == PhotoIndexDeletion.SUBJECT -> storage.clearSwitchData(PhotoSearchSwitch.SUBJECT, otherSwitchOn = true)
                        else -> storage.clearSwitchData(PhotoSearchSwitch.TEXT, otherSwitchOn = true)
                    }
                    clearPendingDeletion(pending)
                    if (!readSettings().isAnyOn) analyzer.close()
                    cleared = true
                }
            }
            true
        }
        if (cleared) onIndexChanged()
        return success
    }

    suspend fun readRow(id: String): IndexedPhoto? {
        flushPendingDeletion()
        return writeMutex.withLock {
            if (getPendingDeletion().isPending || !readSettings().isAnyOn) null else storage.findRow(id)
        }
    }

    suspend fun readRows(): Map<String, IndexedPhoto> = writeMutex.withLock {
        val pending = getPendingDeletion()
        if (!readSettings().isAnyOn || pending == PhotoIndexDeletion.ALL) return@withLock emptyMap()
        val rows = storage.listRows()
        if (!pending.isPending) rows else rows.mapValues { (_, row) ->
            if (pending.blocks(PhotoSearchSwitch.SUBJECT)) row.copy(labels = null, labellerVersion = 0)
            else row.copy(recognizedText = null, textVersion = 0)
        }
    }
}
