package app.receptor.module.pin

internal sealed interface SavedPinState {
    data object None : SavedPinState
    data class Saved(val record: PinRecord) : SavedPinState
    data object Unreadable : SavedPinState
}
