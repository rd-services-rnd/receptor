package receptor.core.modules.pin

object PinEntryPage {
    const val EXTRA = "app.receptor.extra.PIN_PAGE"
    const val LOCK_SCREEN = "lock_screen"

    fun isLockScreen(isOpenedFromReceptor: Boolean, page: String?): Boolean = isOpenedFromReceptor && page == LOCK_SCREEN
}
