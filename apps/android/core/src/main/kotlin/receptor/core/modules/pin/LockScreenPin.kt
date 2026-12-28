package receptor.core.modules.pin

enum class LockScreenPin {
    SAVED,
    MISSING,
    UNKNOWN,
    NO_PROVIDER,
    ;

    companion object {
        fun from(list: SavedPinList): LockScreenPin = when (list) {
            is SavedPinList.Listed -> if (list.pins.any { it.target == PinTarget.LOCK_SCREEN }) SAVED else MISSING
            SavedPinList.Failed -> UNKNOWN
            SavedPinList.NoProvider -> NO_PROVIDER
        }
    }
}
