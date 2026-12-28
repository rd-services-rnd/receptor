package receptor.core.cli.screen

import receptor.core.cli.Args
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.UsageException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class ScreenInputTest {
    private val failures = mutableListOf<String>()
    private val options = Selector.OPTIONS + listOf(
        Opt("at", "POINT", ""), Opt("long", null, ""), Opt("wait", "DURATION", ""),
        Opt("into", "LABEL", ""), Opt("id", "ID", ""), Opt("append", null, ""),
        Opt("ms", "N", ""), Opt("until", "TEXT", ""), Opt("max", "N", ""),
        Opt("timeout", "DURATION", ""), Opt("gone", null, ""),
    )
    private fun args(vararg argv: String) = Args.parse(argv.toList(), options)

    @Test fun pointTapsIgnoreSelectorsAndWaitOptions() {
        val input = ScreenInput.parseTap(args("--at", " -1, +2 ", "--nth=bad", "--wait=bad", "--long"), failures::add)
        assertEquals(ScreenPoint(-1, 2), assertIs<ScreenInput.TapTarget.Point>(input.target.getOrThrow()).point)
        assertEquals(true, input.isLong)
        assertEquals(emptyList(), failures)
    }

    @Test fun selectorTapsParseWaitButElementTapsIgnoreIt() {
        val selected = ScreenInput.parseTap(args("--text", "Go", "--wait=1.5s"), failures::add)
        val target = assertIs<ScreenInput.TapTarget.Match>(selected.target.getOrThrow())
        assertEquals("Go", target.selector.text)
        assertEquals(1500, target.waitMs)
        val element = ScreenInput.parseTap(args("n4", "--role=button", "--nth=-1", "--wait=bad"), failures::add)
        assertEquals("n4", assertIs<ScreenInput.TapTarget.Element>(element.target.getOrThrow()).id)
        assertEquals(emptyList(), failures)
    }

    @Test fun tapErrorsKeepPointSelectorAndMissingTargetPrecedence() {
        val point = ScreenInput.parseTap(args("--at=bad", "--nth=bad"), failures::add)
        assertEquals("points look like 540,1200", assertFailsWith<CommandFailure> { point.target.getOrThrow() }.message)
        val selector = ScreenInput.parseTap(args("--nth=bad", "--wait=bad"), failures::add)
        assertEquals("--nth needs a whole number, got 'bad'", assertFailsWith<UsageException> { selector.target.getOrThrow() }.message)
        val missing = ScreenInput.parseTap(args("--wait=bad"), failures::add)
        assertEquals("missing what to tap: --text, an element id or --at x,y", assertFailsWith<UsageException> { missing.target.getOrThrow() }.message)
        assertEquals(List(3) { "Invalid command arguments" }, failures)
    }

    @Test fun typingKeepsFieldIdAndOldPositionalPrecedence() {
        val field = ScreenInput.parseType(args("hello", "world", "--into=Label", "--id=n1", "--wait=2", "--append"), failures::add)
        val target = assertIs<ScreenInput.TypeTarget.Field>(field.target.getOrThrow())
        assertEquals("Label", target.label)
        assertEquals(2000, target.waitMs)
        assertEquals("hello world", field.text.getOrThrow())
        assertEquals(true, field.isAppend)
        val id = ScreenInput.parseType(args("hello", "--id=n1", "--wait=bad"), failures::add)
        assertEquals("n1", assertIs<ScreenInput.TypeTarget.Element>(id.target.getOrThrow()).id)
        assertEquals("hello", id.text.getOrThrow())
        val old = ScreenInput.parseType(args("n2", "hello", "world"), failures::add)
        assertEquals("n2", assertIs<ScreenInput.TypeTarget.Element>(old.target.getOrThrow()).id)
        assertEquals("hello world", old.text.getOrThrow())
        assertEquals(emptyList(), failures)
    }

    @Test fun typingKeepsMissingTextSeparateFromItsParsedTarget() {
        val input = ScreenInput.parseType(args("n1"), failures::add)
        assertEquals("n1", assertIs<ScreenInput.TypeTarget.Element>(input.target.getOrThrow()).id)
        assertEquals("missing text", assertFailsWith<CommandFailure> { input.text.getOrThrow() }.message)
        val whitespace = ScreenInput.parseType(args("n1", " "), failures::add)
        assertEquals(" ", whitespace.text.getOrThrow())
        assertEquals(listOf("Invalid command arguments"), failures)
    }

    @Test fun swipeKeepsDurationFailureSeparateFromPoints() {
        val input = ScreenInput.parseSwipe(args("1,2", "3,4", "--ms=bad"), failures::add)
        assertEquals(ScreenPoint(1, 2) to ScreenPoint(3, 4), input.points.getOrThrow())
        assertEquals("--ms needs a whole number, got 'bad'", assertFailsWith<UsageException> { input.durationMs.getOrThrow() }.message)
        val unclamped = ScreenInput.parseSwipe(args("1,2", "3,4", "--ms=-1"), failures::add)
        assertEquals(-1, unclamped.durationMs.getOrThrow())
        val missing = ScreenInput.parseSwipe(args("1,2"), failures::add)
        assertEquals("missing end point", assertFailsWith<UsageException> { missing.points.getOrThrow() }.message)
    }

    @Test fun scrollingKeepsUnknownDirectionsAndOnlyReadsMaxWithUntil() {
        val once = ScreenInput.parseScroll(args("n1", "sideways", "--max=bad"), failures::add)
        assertEquals(false, once.target.getOrThrow().isForward)
        assertEquals("n1", assertIs<ScreenInput.ScrollTarget.Element>(once.target.getOrThrow()).id)
        assertIs<ScreenInput.ScrollMode.Once>(once.mode)
        val until = ScreenInput.parseScroll(args("down", "--until=End", "--max=100"), failures::add)
        assertEquals(true, until.target.getOrThrow().isForward)
        assertIs<ScreenInput.ScrollTarget.Page>(until.target.getOrThrow())
        val mode = assertIs<ScreenInput.ScrollMode.Until>(until.mode)
        assertEquals("End", mode.selector.contains)
        assertEquals(100, mode.limit.getOrThrow().requested)
        assertEquals(50, mode.limit.getOrThrow().count)
        assertEquals(emptyList(), failures)
    }

    @Test fun lockSelectsTheLockScreenKey() {
        assertEquals(ScreenInput.ScreenKey.LOCK, ScreenInput.parseKey(args("lock"), failures::add).key.getOrThrow())
    }

    @Test fun keysKeepCaseSensitivityAndExactRefusal() {
        listOf("back", "home", "recents", "notifications", "quick-settings").zip(ScreenInput.ScreenKey.entries).forEach { (raw, key) ->
            assertEquals(key, ScreenInput.parseKey(args(raw), failures::add).key.getOrThrow())
        }
        val input = ScreenInput.parseKey(args("Home"), failures::add)
        val failure = assertFailsWith<CommandFailure> { input.key.getOrThrow() }
        assertEquals(2, failure.code)
        assertEquals("unknown key 'Home'", failure.message)
    }

    @Test fun waitForKeepsFallbackSelectorAndDigitTimeoutRules() {
        val input = ScreenInput.parseWaitFor(args("hello", "world", "--role=button", "--nth=3", "--timeout=2", "--gone"), failures::add)
        val query = input.query.getOrThrow()
        assertEquals(Selector(contains = "hello world"), query.selector)
        assertEquals(2000, query.timeoutMs)
        assertEquals(true, input.isGone)
        val selected = ScreenInput.parseWaitFor(args("--text=Go", "--role=button", "--nth=3"), failures::add).query.getOrThrow()
        assertEquals(Selector(text = "Go", role = "button", nth = 3), selected.selector)
        assertEquals(15000, selected.timeoutMs)
    }

    @Test fun findAndWaitForKeepExactMissingSelectorErrors() {
        val find = ScreenInput.parseFind(args("ignored", "--role=button"), failures::add)
        assertEquals("say what to find: --text, --contains, --desc or --res", assertFailsWith<CommandFailure> { find.selector.getOrThrow() }.message)
        val wait = ScreenInput.parseWaitFor(args("--timeout=bad"), failures::add)
        assertEquals("say what to wait for: --text, --contains or <text>", assertFailsWith<CommandFailure> { wait.query.getOrThrow() }.message)
        val nth = ScreenInput.parseWaitFor(args("--nth=bad", "--timeout=bad"), failures::add)
        assertEquals("--nth needs a whole number, got 'bad'", assertFailsWith<UsageException> { nth.query.getOrThrow() }.message)
    }
}
