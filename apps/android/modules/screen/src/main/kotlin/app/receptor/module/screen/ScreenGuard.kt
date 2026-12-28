package app.receptor.module.screen

internal class ScreenGuard(private val avoided: () -> Set<String>?, private val notifyOwner: () -> Unit) {
    private var paused = false
    private val secureWindows = mutableSetOf<Int>()

    fun isAllowed(pkg: String?, windowId: Int?, sensitive: Boolean): Boolean {
        val selection = avoided() ?: return false
        return pkg != null && pkg !in selection && !sensitive && windowId !in secureWindows
    }

    fun requireAllowed(pkg: String?, windowId: Int?, sensitive: Boolean) {
        if (!isAllowed(pkg, windowId, sensitive)) refuse()
    }

    fun markSecure(windowId: Int) {
        secureWindows.add(windowId)
    }

    fun onAllowedRequest() {
        paused = false
    }

    fun refuse(): Nothing {
        if (!paused) {
            paused = true
            notifyOwner()
        }
        throw ModuleCallFailure(receptor.core.modules.screen.ScreenRefusal.UNAVAILABLE)
    }
}
