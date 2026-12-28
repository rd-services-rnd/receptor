package app.receptor.broker.shared

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import receptor.core.Clock
import receptor.core.shared.AccessiblePhoto
import receptor.core.shared.ContactSheetGrid
import receptor.core.shared.ContactSheetLayout
import receptor.core.shared.PhotoSheetEntry
import receptor.core.shared.PhotoSheetRequest
import receptor.core.shared.PhotoSheetResult
import receptor.core.shared.SheetCell

internal interface SheetSurface : AutoCloseable {
    suspend fun decodeAndDraw(cell: SheetCell, photo: AccessiblePhoto, timeoutMs: Long): Boolean
    fun drawEmpty(cell: SheetCell)
    fun encodeJpeg(): ByteArray
}

internal class ContactSheetBuilder(
    private val createSurface: (ContactSheetGrid) -> SheetSurface,
    private val clock: Clock,
    private val budgetMs: Long = DEFAULT_BUDGET_MS,
) {
    suspend fun build(
        request: PhotoSheetRequest,
        findPhoto: suspend (String, String) -> AccessiblePhoto?,
    ): PhotoSheetResult {
        val context = currentCoroutineContext()
        context.ensureActive()
        val deadlineMs = clock.now() + budgetMs
        val grid = ContactSheetLayout.plan(request.photoIds.size, request.adaptiveColumns)
        val entries = mutableListOf<PhotoSheetEntry>()
        val unopened = mutableListOf<PhotoSheetEntry>()
        var timedOutCount = 0
        return createSurface(grid).use { surface ->
            for ((index, id) in request.photoIds.withIndex()) {
                context.ensureActive()
                val cell = grid.cells[index]
                val timedOut = timedOutCount > 0 || clock.now() >= deadlineMs
                val photo = if (timedOut) null else findPhoto(id, request.connectionId)
                context.ensureActive()
                val drawn = photo != null && surface.decodeAndDraw(cell, photo, maxOf(1L, deadlineMs - clock.now()))
                val entry = PhotoSheetEntry(cell.number, id, isMissing = !drawn)
                entries += entry
                if (!drawn) {
                    surface.drawEmpty(cell)
                    if (timedOut) timedOutCount++ else unopened += entry
                }
            }
            context.ensureActive()
            val jpeg = surface.encodeJpeg()
            context.ensureActive()
            PhotoSheetResult(jpeg, grid.widthPx, grid.heightPx, entries, unopened, timedOutCount)
        }
    }

    private companion object {
        const val DEFAULT_BUDGET_MS = 15_000L
    }
}
