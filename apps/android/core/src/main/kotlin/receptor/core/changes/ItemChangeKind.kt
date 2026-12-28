package receptor.core.changes

enum class ItemChangeKind(val canBeUndone: Boolean) {
    ADD(true),
    EDIT(true),
    DELETE(false),
}
