package app.receptor.broker.screen

import android.view.ViewConfiguration
import app.receptor.broker.apps.AppGate
import app.receptor.broker.apps.requireScreenAccess
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.risk.Risks
import app.receptor.broker.commands.Describe
import kotlinx.coroutines.delay
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.apps.AppLabels.Fallback
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.cli.screen.ScreenInput
import receptor.core.cli.screen.Selector
import receptor.core.features.Feature
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.Point
import receptor.core.modules.screen.PressKind
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenKey as ScreenKeyValue
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenRequest as Request
import receptor.core.policy.MessagingGate
import receptor.core.screen.ActTarget
import receptor.core.screen.GesturePolicy

abstract class ScreenAction(protected val app: BrokerApp) : Command() {
    override val tier = Tier.ACT
    override val feature = Feature.SCREEN_CONTROL

    protected suspend fun settle() {
        delay(SETTLE_MS)
    }

    companion object {
        private const val SETTLE_MS = 150L
    }
}

class ScreenTap(app: BrokerApp) : ScreenAction(app) {
    override val arguments = ArgumentParser(ScreenInput::parseTap)
    override fun describe(call: Call) = Describe.screen(app, call, call.arguments(arguments).description)
    override val name = "screen tap"
    override fun isMessagingAct(call: Call) = true
    override val usage = "(<id> | --text T | --contains T | --desc L | --res ID | --at x,y)"
    override val summary = "Tap an element by what it says, by ID from the last dump, or at a point"
    override val options = listOf(Opt("at", "X,Y", "tap a point instead"), Opt("long", null, "long-press"),
        Opt("wait", "DURATION", "how long to wait for the element to appear (default 5s)")) + Selector.OPTIONS
    override val details = """
        A tap by what an element says waits for it to appear and for the screen to settle,
        so scripts need no sleeps. If several elements match, add --nth or --role.
          receptor screen tap --text "Delete" --role button
          receptor screen tap --contains "Scale app" --nth 1
    """.trimIndent()

    override suspend fun run(call: Call): Int {
        AppGate.awaitNoRequests(app, call.caller.connectionId)
        val input = call.arguments(arguments)
        val kind = if (input.isLong) PressKind.LONG else PressKind.TAP
        when (val target = input.target.getOrThrow()) {
            is ScreenInput.TapTarget.Point -> {
                val frame = app.screen.snapshot(call)
                val point = Point(target.point.x, target.point.y)
                app.screen.admitGesture(call, frame, point, tap = true)
                app.screen.dispatch(call, frame.packageName, ScreenCall.PRESS, Request.Press(frame.packageName, point, kind))
            }
            is ScreenInput.TapTarget.Match -> press(call, Find.one(app, call, target.selector, target.waitMs), kind)
            is ScreenInput.TapTarget.Element -> press(call, Find.element(app, call, target.id), kind)
        }
        settle()
        return Exit.OK
    }

    private suspend fun press(call: Call, selected: Find.Selection, kind: PressKind) {
        val current = app.screen.admitSelection(call, selected)
        val frame = current.frame
        app.screen.dispatch(call, frame.packageName, ScreenCall.PRESS, Request.Press(frame.packageName, frame.toRef(current.node), kind))
    }
}

class ScreenType(app: BrokerApp) : ScreenAction(app) {
    override val arguments = ArgumentParser(ScreenInput::parseType)
    override fun describe(call: Call) = Describe.screen(app, call, call.arguments(arguments).description)
    override val name = "screen type"
    override fun isMessagingAct(call: Call) = true
    override val usage = "TEXT (--into LABEL | --id ID)   (or the old form: <id> <text>)"
    override val summary = "Put text into a field (replaces what's there unless --append)"
    override val options = ScreenInput.TYPE_OPTIONS

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val selected = when (val target = input.target.getOrThrow()) {
            is ScreenInput.TypeTarget.Field -> Find.field(app, call, target.label, target.waitMs)
            is ScreenInput.TypeTarget.Element -> Find.element(app, call, target.id)
        }
        val current = app.screen.admitSelection(call, selected)
        val frame = current.frame
        val field = current.node
        val pkg = frame.packageName
        if (NodeFlag.PASSWORD in field.flags) {
            if (!Risks.isOnForCallingAgent(Risks.Switch.PASSWORDS)) throw Reasons.fail(Reason.HIDDEN,
                "Password fields are hidden from agents.", "Don't look for another way to fill it.")
            Risks.recordUse(app, call.caller.connectionId, Risks.Switch.PASSWORDS, "typed into a password field")
        }
        val text = input.text.getOrThrow()
        val args = BrokerLog.catchAndRecordFailure("Invalid screen type input") {
            Request.Type(pkg, frame.toRef(field), text, input.isAppend)
        }.getOrNull() ?: throw ScreenRefusal.INVALID.toFailure()
        app.screen.dispatch(call, pkg, ScreenCall.TYPE, args)
        settle()
        return Exit.OK
    }
}

class ScreenSwipe(
    app: BrokerApp,
    private val readTouchSlopPx: () -> Int = { ViewConfiguration.get(app).scaledTouchSlop },
) : ScreenAction(app) {
    override val arguments = ArgumentParser(ScreenInput::parseSwipe)
    override fun describe(call: Call) = Describe.screen(app, call, call.arguments(arguments).description)
    override val name = "screen swipe"
    override val usage = "<x1,y1> <x2,y2>"
    override val summary = "Swipe from one point to another"
    override val options = listOf(Opt("ms", "MILLISECONDS", "how long the swipe takes (default 300)"))

    override suspend fun check(call: Call) {
        if (!call.arguments(arguments).hasTwoPoints) throw UsageException("Use $name $usage")
    }

    override fun isMessagingAct(call: Call): Boolean {
        val (start, end) = call.arguments(arguments).points.getOrThrow()
        return MessagingGate.isSwipeATap(start, end, readTouchSlopPx())
    }

    override suspend fun run(call: Call): Int {
        AppGate.awaitNoRequests(app, call.caller.connectionId)
        val input = call.arguments(arguments)
        val (start, end) = input.points.getOrThrow()
        val frame = app.screen.snapshot(call)
        val points = listOf(Point(start.x, start.y), Point(end.x, end.y))
        val tap = isMessagingAct(call) || frame.canPress(points.first(), points.last(), readTouchSlopPx())
        val durationMs = GesturePolicy.SCREEN.toDurationMs(input.durationMs.getOrThrow()).toInt()
        app.screen.admitGesture(call, frame, points.first(), tap)
        app.screen.dispatch(call, frame.packageName, ScreenCall.GESTURE, Request.Gesture(frame.packageName, points, durationMs))
        settle()
        return Exit.OK
    }
}

class ScreenScroll(app: BrokerApp) : ScreenAction(app) {
    override val arguments = ArgumentParser(ScreenInput::parseScroll)
    override fun describe(call: Call) = Describe.screen(app, call, call.arguments(arguments).description)
    override val name = "screen scroll"
    override val usage = "(up|down) [--until SELECTOR]   (or: <id> up|down)"
    override val summary = "Scroll the page, or until something appears"
    override val options = listOf(
        Opt("until", "TEXT", "keep scrolling until an element containing this text is on screen"),
        Opt("max", "N", "at most this many scrolls with --until (default 10)"),
    )

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val target = input.target.getOrThrow()
        val mode = input.mode
        if (mode is ScreenInput.ScrollMode.Once) {
            scroll(call, target)
            return Exit.OK
        }
        mode as ScreenInput.ScrollMode.Until
        val limit = mode.limit.getOrThrow()
        repeat(limit.count) {
            if (isOnScreen(call, mode.selector)) return Exit.OK
            try {
                scroll(call, target)
            } catch (failure: CommandFailure) {
                if (failure.code != Exit.FAILED) throw failure
                BrokerLog.recordFailure("Screen scroll could not continue")
                throw Reasons.fail(Reason.NOT_FOUND, "Reached the end without finding \"${mode.text}\".", "Run `receptor screen dump` to see what is there.")
            }
        }
        if (isOnScreen(call, mode.selector)) return Exit.OK
        throw Reasons.fail(Reason.NOT_FOUND, "Scrolled ${limit.requested} times without finding \"${mode.text}\".", "Try --max with a bigger number.")
    }

    private suspend fun isOnScreen(call: Call, selector: Selector): Boolean {
        val (frame, found) = Find.all(app, call, selector)
        app.prefs.apps()[frame.packageName].requireScreenAccess(read = true)
        app.sessions.recordScreenText(call)
        return found.isNotEmpty()
    }

    private suspend fun scroll(call: Call, target: ScreenInput.ScrollTarget) {
        val selected = if (target is ScreenInput.ScrollTarget.Element) Find.element(app, call, target.id) else findScrollable(call)
        val kind = if (target.isForward) PressKind.SCROLL_FORWARD else PressKind.SCROLL_BACKWARD
        val isElement = target is ScreenInput.ScrollTarget.Element
        val current = app.screen.admitSelection(call, selected, tap = isElement)
        val frame = current.frame
        app.screen.dispatch(call, frame.packageName, ScreenCall.PRESS, Request.Press(frame.packageName, frame.toRef(current.node), kind))
        settle()
    }

    private suspend fun findScrollable(call: Call): Find.Selection {
        val frame = app.screen.snapshot(call)
        val node = frame.nodes.filter { NodeFlag.SCROLLABLE in it.flags && NodeFlag.VISIBLE in it.flags }
            .maxByOrNull {
                val width = (it.bounds.right.toLong() - it.bounds.left).coerceAtMost(Int.MAX_VALUE.toLong())
                val height = (it.bounds.bottom.toLong() - it.bounds.top).coerceAtMost(Int.MAX_VALUE.toLong())
                width * height
            } ?: throw Reasons.fail(Reason.NOT_FOUND, "Nothing on screen scrolls.", "Run `receptor screen dump` to see what is there.")
        return Find.Selection(frame, node)
    }
}

class ScreenKey(app: BrokerApp) : ScreenAction(app) {
    override val arguments = ArgumentParser(ScreenInput::parseKey)
    override fun describe(call: Call) = Describe.screen(app, call, call.arguments(arguments).description)
    override val name = "screen key"
    override val usage = "back|home|recents|notifications|quick-settings|lock"
    override val summary = "Press a system button"

    override suspend fun run(call: Call): Int {
        val pkg = ActTarget.requireKnownPackage(app.screen.front())
        val key = ScreenKeyValue.valueOf(call.arguments(arguments).key.getOrThrow().name)
        AppGate.admitSystemKey(app, call, pkg)
        app.screen.dispatch(call, pkg, ScreenCall.KEY, Request.Key(pkg, key))
        settle()
        return Exit.OK
    }
}

class ScreenWaitFor(app: BrokerApp) : ScreenAction(app) {
    override val arguments = ArgumentParser(ScreenInput::parseWaitFor)
    override fun describe(call: Call) = Describe.screen(app, call, call.arguments(arguments).description)
    override val name = "screen wait-for"
    override val usage = "(SELECTOR | <text>) [--gone]"
    override val summary = "Wait until something is on screen, or gone (exits 124 on timeout)"
    override val tier = Tier.READ
    override val options = listOf(
        Opt("timeout", "DURATION", "how long to wait (default 15s)"),
        Opt("gone", null, "wait until it is no longer on screen"),
    ) + Selector.OPTIONS

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val query = input.query.getOrThrow()
        val deadline = app.clock.now() + query.timeoutMs
        val gone = input.isGone
        while (app.clock.now() < deadline) {
            val found = Find.all(app, call, query.selector).second.isNotEmpty()
            if (found != gone) {
                call.out(if (gone) "gone" else "found")
                return Exit.OK
            }
            delay(WAIT_POLL_MS)
        }
        call.err("receptor screen wait-for: timeout: ${if (gone) "still on screen" else "nothing"} ${query.selector.describe()} after the time limit.")
        return Exit.TIMEOUT
    }

    companion object {
        private const val WAIT_POLL_MS = 300L
    }
}

class ScreenFind(app: BrokerApp) : ScreenAction(app) {
    override val arguments = ArgumentParser(ScreenInput::parseFind)
    override fun describe(call: Call) = Describe.screen(app, call, call.arguments(arguments).description)
    override val name = "screen find"
    override val usage = "SELECTOR"
    override val summary = "Print the elements that match; exits 1 if none (a script's assertion)"
    override val tier = Tier.READ
    override val options = Selector.OPTIONS

    override suspend fun run(call: Call): Int {
        val selector = call.arguments(arguments).selector.getOrThrow()
        val (frame, found) = Find.all(app, call, selector)
        val label = app.labels.readOrUsePackageName(frame.packageName, Fallback.HEALTH_CONNECT)
        if (found.isEmpty()) throw Find.notFound(label, selector)
        call.emitList(found.map { node ->
            buildJsonObject {
                put("text", ScreenText.redact(app, node.text ?: node.desc).orEmpty())
                put("role", ScreenText.redact(app, node.role) ?: "text")
                put("x", node.bounds.centreX())
                put("y", node.bounds.centreY())
            }
        })
        return Exit.OK
    }
}
