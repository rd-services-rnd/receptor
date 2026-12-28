package receptor.core.cli.screen

import receptor.core.Exit
import receptor.core.cli.Args
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.parseArgument

sealed interface ScreenInput {
    class Tap(val target: Result<TapTarget>, val isLong: Boolean, val description: ScreenDescriptionInput) : ScreenInput
    class Type(val target: Result<TypeTarget>, val text: Result<String>, val isAppend: Boolean, val description: ScreenDescriptionInput) : ScreenInput
    class Swipe(val hasTwoPoints: Boolean, val points: Result<Pair<ScreenPoint, ScreenPoint>>, val durationMs: Result<Long>, val description: ScreenDescriptionInput) : ScreenInput
    class Scroll(val target: Result<ScrollTarget>, val mode: ScrollMode, val description: ScreenDescriptionInput) : ScreenInput
    class Key(val key: Result<ScreenKey>, val description: ScreenDescriptionInput) : ScreenInput
    class WaitFor(val query: Result<WaitQuery>, val isGone: Boolean, val description: ScreenDescriptionInput) : ScreenInput
    class Find(val selector: Result<Selector>, val description: ScreenDescriptionInput) : ScreenInput

    sealed interface TapTarget {
        class Point(val point: ScreenPoint) : TapTarget
        class Match(val selector: Selector, val waitMs: Long) : TapTarget
        class Element(val id: String) : TapTarget
    }

    sealed interface TypeTarget {
        class Field(val label: String, val waitMs: Long) : TypeTarget
        class Element(val id: String) : TypeTarget
    }

    sealed interface ScrollTarget {
        val isForward: Boolean
        class Page(override val isForward: Boolean) : ScrollTarget
        class Element(val id: String, override val isForward: Boolean) : ScrollTarget
    }

    sealed interface ScrollMode {
        data object Once : ScrollMode
        class Until(val text: String, val selector: Selector, val limit: Result<ScrollLimit>) : ScrollMode
    }

    class ScrollLimit(val requested: Int) {
        val count = requested.coerceIn(1, MAX_SCROLLS)
    }

    enum class ScreenKey { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, LOCK }

    class WaitQuery(val selector: Selector, val timeoutMs: Long)

    companion object {
        private const val DEFAULT_WAIT_MS = 5_000L
        private const val DEFAULT_TIMEOUT_MS = 15_000L
        private const val DEFAULT_SWIPE_MS = 300L
        private const val DEFAULT_SCROLLS = 10
        private const val MAX_SCROLLS = 50

        val TYPE_OPTIONS = listOf(
            Opt("into", "LABEL", "the field with this label or hint"),
            Opt("id", "ID", "the field's id from the last dump"),
            Opt("append", null, "add to the existing text"),
            Opt("wait", "DURATION", "how long to wait for the field (default 5s)"),
        )

        fun parseTap(args: Args, recordInputFailure: (String) -> Unit) = Tap(
            parseArgument(recordInputFailure) {
                args.opt("at")?.let { return@parseArgument TapTarget.Point(ScreenPoint.parse(it)) }
                val selector = Selector.parse(args)
                if (!selector.empty) TapTarget.Match(selector, ScreenDuration.parse(args.opt("wait"), DEFAULT_WAIT_MS))
                else TapTarget.Element(args.positional(0, "what to tap: --text, an element id or --at x,y"))
            },
            args.flag("long"),
            ScreenDescriptionInput.parse(args),
        )

        fun parseType(args: Args, recordInputFailure: (String) -> Unit): Type {
            val into = args.opt("into")
            val id = args.opt("id")
            return Type(
                parseArgument(recordInputFailure) {
                    when {
                        into != null -> TypeTarget.Field(into, ScreenDuration.parse(args.opt("wait"), DEFAULT_WAIT_MS))
                        id != null -> TypeTarget.Element(id)
                        else -> TypeTarget.Element(args.positional(0, "the text, with --into LABEL"))
                    }
                },
                parseArgument(recordInputFailure) {
                    val words = if (into != null || id != null) args.positionals else args.positionals.drop(1)
                    words.joinToString(" ").ifEmpty { throw CommandFailure(Exit.USAGE, "missing text") }
                },
                args.flag("append"),
                ScreenDescriptionInput.parse(args),
            )
        }

        fun parseSwipe(args: Args, recordInputFailure: (String) -> Unit) = Swipe(
            args.positionals.size == 2,
            parseArgument(recordInputFailure) {
                ScreenPoint.parse(args.positional(0, "start point")) to ScreenPoint.parse(args.positional(1, "end point"))
            },
            parseArgument(recordInputFailure) { args.int("ms")?.toLong() ?: DEFAULT_SWIPE_MS },
            ScreenDescriptionInput.parse(args),
        )

        fun parseScroll(args: Args, recordInputFailure: (String) -> Unit) = Scroll(
            parseArgument(recordInputFailure) {
                val first = args.positional(0, "up or down")
                if (first == "up" || first == "down") ScrollTarget.Page(first == "down")
                else ScrollTarget.Element(first, args.positional(1, "up or down") == "down")
            },
            args.opt("until")?.let {
                ScrollMode.Until(it, Selector(contains = it), parseArgument(recordInputFailure) { ScrollLimit(args.int("max") ?: DEFAULT_SCROLLS) })
            } ?: ScrollMode.Once,
            ScreenDescriptionInput.parse(args),
        )

        fun parseKey(args: Args, recordInputFailure: (String) -> Unit) = Key(parseArgument(recordInputFailure) {
            when (val key = args.positional(0, "key")) {
                "back" -> ScreenKey.BACK
                "home" -> ScreenKey.HOME
                "recents" -> ScreenKey.RECENTS
                "notifications" -> ScreenKey.NOTIFICATIONS
                "quick-settings" -> ScreenKey.QUICK_SETTINGS
                "lock" -> ScreenKey.LOCK
                else -> throw CommandFailure(Exit.USAGE, "unknown key '$key'")
            }
        }, ScreenDescriptionInput.parse(args))

        fun parseWaitFor(args: Args, recordInputFailure: (String) -> Unit) = WaitFor(
            parseArgument(recordInputFailure) {
                val selector = Selector.parse(args).let {
                    if (it.empty) Selector(contains = args.positionals.joinToString(" ").ifEmpty {
                        throw CommandFailure(Exit.USAGE, "say what to wait for: --text, --contains or <text>")
                    }) else it
                }
                val raw = args.opt("timeout")
                WaitQuery(selector, ScreenDuration.parse(if (raw?.all { it.isDigit() } == true) raw + "s" else raw, DEFAULT_TIMEOUT_MS))
            },
            args.flag("gone"),
            ScreenDescriptionInput.parse(args),
        )

        fun parseFind(args: Args, recordInputFailure: (String) -> Unit) = Find(parseArgument(recordInputFailure) {
            Selector.parse(args).also {
                if (it.empty) throw CommandFailure(Exit.USAGE, "say what to find: --text, --contains, --desc or --res")
            }
        }, ScreenDescriptionInput.parse(args))
    }
}
