package receptor.core.screen

sealed interface SavedPinPlace<out N> {
    data class Keypad<N>(val field: N) : SavedPinPlace<N>
    data class Field<N>(val node: N) : SavedPinPlace<N>
    data object NoPasswordField : SavedPinPlace<Nothing>
}

class SavedPinPlacement<N : Any>(private val isAppPasswordField: (N) -> Boolean) {
    fun toPlace(focusedField: N?, visiblePasswordField: N?, hasEveryDigitKey: Boolean): SavedPinPlace<N> {
        val field = (focusedField ?: visiblePasswordField)?.takeIf(isAppPasswordField) ?: return SavedPinPlace.NoPasswordField
        return if (hasEveryDigitKey) SavedPinPlace.Keypad(field) else SavedPinPlace.Field(field)
    }
}
