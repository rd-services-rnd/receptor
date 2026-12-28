package app.receptor.broker.screen

import app.receptor.broker.BrokerApp
import app.receptor.broker.phone.HiddenNotifications
import app.receptor.broker.risk.Risks
import app.receptor.broker.apps.requireScreenAccess
import kotlinx.coroutines.delay
import receptor.core.apps.AppLabels.Fallback
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.screen.Selector
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.screen.FieldTexts
import receptor.core.screen.NodePress

internal object Find {
    private const val POLL_MS = 250L

    class Selection(val frame: ScreenFrame, val node: Node, private val resolve: (ScreenFrame) -> Node? = { it.requireElement(node) }) {
        fun refresh(fresh: ScreenFrame): Selection {
            val current = resolve(fresh)?.takeIf { it.matchesTarget(node) } ?: throw ScreenRefusal.MOVED.toFailure()
            return Selection(fresh, current, resolve)
        }
    }

    private fun Selector.matches(app: BrokerApp, node: Node): Boolean {
        val shown = ScreenText.redact(app, node.text)?.trim()
        val description = ScreenText.redact(app, node.desc)?.trim()
        if (text != null && !(shown.equals(text, true) || (shown.isNullOrBlank() && description.equals(text, true)))) return false
        val part = contains
        if (part != null && !(shown?.contains(part, true) == true || description?.contains(part, true) == true)) return false
        if (desc != null && !description.equals(desc, true)) return false
        val resId = ScreenText.redact(app, node.res)
        if (res != null && resId?.substringAfter(":id/") != res && resId != res) return false
        return role == null || ScreenText.redact(app, node.role).equals(role, true)
    }

    suspend fun all(app: BrokerApp, call: Call, selector: Selector): Pair<ScreenFrame, List<Node>> {
        val frame = app.screen.snapshot(call)
        return frame to matches(app, frame, selector)
    }

    private fun matches(app: BrokerApp, frame: ScreenFrame, selector: Selector): List<Node> {
        val readable = HiddenNotifications.getReadableNodes(app, frame.packageName)
        val allowed = frame.nodes.filter { node ->
            NodeFlag.VISIBLE in node.flags &&
                (NodeFlag.PASSWORD !in node.flags || Risks.isOnForCallingAgent(Risks.Switch.PASSWORDS)) &&
                !app.typedPinMask.isMasked(frame.packageName, node.toField()) &&
                readable.isReadable(node.text, node.desc) && selector.matches(app, node)
        }
        val target = NodePress<Node>({ frame.parents(it).drop(1).firstOrNull() }, { NodeFlag.CLICKABLE in it.flags }, { _, _ -> false })
        return allowed.distinctBy { target.toPressTarget(it).bounds }
    }

    suspend fun one(app: BrokerApp, call: Call, selector: Selector, waitMs: Long): Selection {
        val end = app.clock.now() + waitMs
        while (true) {
            val (frame, found) = all(app, call, selector)
            val label = app.labels.readOrUsePackageName(frame.packageName, Fallback.HEALTH_CONNECT)
            if (found.size == 1 || (found.size > 1 && selector.nth != null)) {
                val i = (selector.nth ?: 1) - 1
                if (i in found.indices) return Selection(frame, found[i]) { fresh ->
                    val current = matches(app, fresh, selector)
                    if (selector.nth == null) current.singleOrNull() else current.getOrNull(i)
                }
                throw Reasons.fail(Reason.NOT_FOUND, "Only ${found.size} things in $label match: ${selector.describe()}.", "Run `receptor screen dump` to see what is there.")
            }
            if (found.size > 1) {
                app.prefs.apps()[frame.packageName].requireScreenAccess(read = true)
                app.sessions.recordScreenText(call)
                val list = found.take(5).joinToString("; ") { node ->
                    val words = ScreenText.redact(app, node.text ?: node.desc).orEmpty().take(30)
                    val role = ScreenText.redact(app, node.role) ?: "text"
                    "\"$words\" $role @${node.bounds.centreX()},${node.bounds.centreY()}"
                }
                throw Reasons.fail(Reason.AMBIGUOUS, "${found.size} things in $label match (${selector.describe()}): $list", "Add --nth or --role.")
            }
            if (app.clock.now() >= end) throw notFound(label, selector)
            delay(POLL_MS)
        }
    }

    suspend fun field(app: BrokerApp, call: Call, label: String, waitMs: Long): Selection {
        val end = app.clock.now() + waitMs
        while (true) {
            val frame = app.screen.snapshot(call)
            val found = listLabelledFields(app, frame, label)
            val appLabel = app.labels.readOrUsePackageName(frame.packageName, Fallback.HEALTH_CONNECT)
            if (found.size == 1) return Selection(frame, found.single()) { fresh ->
                listLabelledFields(app, fresh, label).singleOrNull()
            }
            if (found.size > 1) throw Reasons.fail(Reason.AMBIGUOUS, "${found.size} fields in $appLabel are labelled \"$label\".", "Use --id from `receptor screen dump`.")
            if (app.clock.now() >= end) throw Reasons.fail(Reason.NOT_FOUND, "No field in $appLabel is labelled \"$label\".", "Run `receptor screen dump` to see what is there.")
            delay(POLL_MS)
        }
    }

    private fun listLabelledFields(app: BrokerApp, frame: ScreenFrame, label: String): List<Node> {
        val readable = HiddenNotifications.getReadableNodes(app, frame.packageName)
        val ordered = frame.nodes.filter {
            NodeFlag.VISIBLE in it.flags && !app.typedPinMask.isMasked(frame.packageName, it.toField()) && readable.isReadable(it.text, it.desc)
        }
        val labels = ordered.filter { it.labelFor != null }.associateBy { it.labelFor }
        fun toReadable(text: String?) = ScreenText.redact(app, readable.toReadableText(text))
        fun says(node: Node): Boolean =
            FieldTexts(toReadable(node.hint), toReadable(node.desc), toReadable(node.text),
                NodeFlag.PASSWORD in node.flags, false, toReadable(labels[node.id]?.text)).isLabelled(label)
        val direct = ordered.filter { NodeFlag.EDITABLE in it.flags && says(it) }
        val after = ordered.withIndex().filter { (_, node) -> NodeFlag.EDITABLE !in node.flags && says(node) }
            .mapNotNull { (i, _) -> ordered.drop(i + 1).firstOrNull { NodeFlag.EDITABLE in it.flags } }
        return (direct + after).distinct()
    }

    suspend fun element(app: BrokerApp, call: Call, id: String): Selection {
        val cached = ScreenMemory.find(call.caller.connectionId, id)
            ?: throw CommandFailure(receptor.core.Exit.USAGE, "no element $id in your last 'receptor screen dump'; dump again")
        val frame = app.screen.snapshot(call)
        return element(frame, cached.node, id) { ScreenDumpRows.toDisplayNode(app, frame.packageName, it) }
    }

    internal fun element(frame: ScreenFrame, previous: Node, id: String, display: (Node) -> Node = { it }): Selection {
        val resolved = frame.nodes.singleOrNull {
            NodeFlag.VISIBLE in it.flags && it.bounds == previous.bounds &&
                ScreenDumpRows.toTarget(display(it)).matchesTarget(previous)
        } ?: throw CommandFailure(receptor.core.Exit.RETRY_LATER, "$id is gone from the screen; dump again")
        return Selection(frame, resolved)
    }

    fun notFound(label: String, selector: Selector) =
        Reasons.fail(Reason.NOT_FOUND, "Nothing in $label ${selector.describe()}.", "Run `receptor screen dump` to see what is there.")
}
