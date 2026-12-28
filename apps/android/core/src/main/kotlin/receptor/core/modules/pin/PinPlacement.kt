package receptor.core.modules.pin

import receptor.core.apps.SystemPackages
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.screen.PinKey
import receptor.core.screen.SavedPinPlace
import receptor.core.screen.SavedPinPlacement

object PinPlacement {
    class Place(val field: Node, val keys: List<Node>)

    fun find(request: PinRequest.FindPlace): Place? {
        val pkg = request.packageName
        val isLockScreen = pkg == SystemPackages.SYSTEM_UI
        val visible = request.nodes.filter { NodeFlag.VISIBLE in it.flags }
        val app = visible.filter { it.packageName == pkg }
        val keys = findKeys(if (isLockScreen) app else visible, isLockScreen)
        if (isLockScreen) {
            val display = app.firstOrNull {
                isLockField(it)
            } ?: return null
            return Place(display, keys.takeIf { it.isNotEmpty() } ?: return null)
        }

        val place = SavedPinPlacement<Node> { it.packageName == pkg && NodeFlag.PASSWORD in it.flags }.toPlace(
            visible.firstOrNull { NodeFlag.FOCUSED in it.flags && NodeFlag.EDITABLE in it.flags },
            app.firstOrNull { NodeFlag.PASSWORD in it.flags },
            keys.isNotEmpty(),
        )
        return when (place) {
            SavedPinPlace.NoPasswordField -> null
            is SavedPinPlace.Keypad -> Place(place.field, keys)
            is SavedPinPlace.Field -> place.node.takeIf { NodeFlag.EDITABLE in it.flags }?.let { Place(it, emptyList()) }
        }
    }

    fun isLockField(node: Node): Boolean =
        node.packageName == SystemPackages.SYSTEM_UI &&
            (NodeFlag.PASSWORD in node.flags || node.res?.substringAfter(":id/") in lockFields)

    fun isLockEnter(node: Node): Boolean =
        node.packageName == SystemPackages.SYSTEM_UI && NodeFlag.VISIBLE in node.flags &&
            (node.res?.endsWith(":id/key_enter") == true || node.desc?.lowercase() in enterLabels)

    private fun findKeys(nodes: List<Node>, isLockScreen: Boolean): List<Node> {
        val keys = PinLimits.digits.map { digit ->
            nodes.firstOrNull { NodeFlag.PASSWORD !in it.flags && matchesDigit(it, digit, isLockScreen) } ?: return emptyList()
        }
        return keys.takeIf { it.map(Node::id).distinct().size == it.size }.orEmpty()
    }

    private fun matchesDigit(node: Node, digit: Char, isLockScreen: Boolean): Boolean =
        if (isLockScreen) PinKey(node.res, node.text ?: node.desc).matchesLockDigit(digit)
        else PinKey(null, node.text ?: node.desc).matchesAppDigit(digit)

    private val lockFields = setOf("pinEntry", "passwordEntry")
    private val enterLabels = setOf("enter", "ok", "done")
}
