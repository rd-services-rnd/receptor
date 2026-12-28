package receptor.core.modules.pin

sealed interface SavedPinList {
    class Listed(val pins: List<PinReply.Listed.Entry>) : SavedPinList

    data object NoProvider : SavedPinList

    data object Failed : SavedPinList

    fun listAppPackages(): List<String> = when (this) {
        is Listed -> pins.map { it.target }.filter(PinTarget::isApp).sorted()
        NoProvider, Failed -> emptyList()
    }
}
