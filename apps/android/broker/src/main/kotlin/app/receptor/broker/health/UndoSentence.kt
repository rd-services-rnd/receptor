package app.receptor.broker.health

internal fun buildUndoSentence(undo: HealthStore.Undo): String {
    val noun = HealthRecordTypes.toNoun(undo.items.first().type)
    val restoredCount = undo.items.count { it.known }
    val requestedCount = undo.items.size
    val what = when {
        restoredCount < requestedCount -> "$restoredCount of $requestedCount $noun entries"
        requestedCount == 1 -> "a $noun entry"
        else -> "$requestedCount $noun entries"
    }
    return when (undo.kind) {
        "added" -> "Removed $what an agent added"
        "changed" -> "Put back $what an agent changed"
        else -> "Put back $what"
    }
}
