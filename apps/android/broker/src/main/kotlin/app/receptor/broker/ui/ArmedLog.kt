package app.receptor.broker.ui

internal class ArmedLog(private val record: () -> Unit) {
    private var hasLogged = false
    private var lastKey: Any? = null

    fun recordOncePerKey(armKey: Any?) {
        if (hasLogged && lastKey == armKey) return
        hasLogged = true
        lastKey = armKey
        record()
    }
}
