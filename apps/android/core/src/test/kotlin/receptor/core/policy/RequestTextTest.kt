package receptor.core.policy

import receptor.core.cli.Description
import receptor.core.cli.Tier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RequestTextTest {
    private fun request(action: String = "receptor x", description: Description? = null, steps: List<RequestStep> = emptyList(), act: MessagingAct? = null) =
        ConfirmRequest("c1", "Claude", Tier.OUTBOUND, action, null, description = description, steps = steps, messagingAct = act)

    @Test fun ordinaryTextIsUnchanged() {
        val texts = listOf(
            "On my way\nsee you soon\n\nAlex",
            "a\n\n\n\nb",
            "def f():\n\treturn 1\n                    # deep",
            "Zoë – “quoted” … 50 % 日本語 한국어 ไทย",
            "العربية ۝١ עברית",
            "👨‍👩‍👧‍👦 ❤️‍🔥 👩🏽‍⚕️ 🏳️‍🌈 🙂‍↔️ 1️⃣ ☎︎ 🏴󠁧󠁢󠁥󠁮󠁧󠁿 🇦🇺",
            "ශ්‍රී ලංකා می‌خواهم क्‍ष",
            "receptor sms send --to '+61 400 000 000' 'it'\\''s me'",
            "葛\uDB40\uDD00 \u182D\u180B",
            "",
        )
        for (text in texts) assertEquals(text, RequestText.toVisible(text))
    }

    @Test fun windowsLineEndingsAreLineBreaks() {
        assertEquals("a\nb", RequestText.toVisible("a\r\nb"))
    }

    @Test fun hiddenCharactersShowTheirCode() {
        val hidden = mapOf(
            "photo\u202Egpj.exe" to "photo⟨U+202E⟩gpj.exe",
            "a\u200Bb" to "a⟨U+200B⟩b",
            "a\u200Db" to "a⟨U+200D⟩b",
            "a\u2028b" to "a⟨U+2028⟩b",
            "a\rb" to "a⟨U+000D⟩b",
            "a\u001B[2Kb" to "a⟨U+001B⟩[2Kb",
            "a\u0000b" to "a⟨U+0000⟩b",
            "a\u3164b" to "a⟨U+3164⟩b",
            "a\uFE0F\uFE0F" to "a\uFE0F⟨U+FE0F⟩",
            "a\uDB40\uDC41" to "a⟨U+E0041⟩",
            "\u2066a\u2069" to "⟨U+2066⟩a⟨U+2069⟩",
        )
        for ((text, shown) in hidden) assertEquals(shown, RequestText.toVisible(text))
    }

    @Test fun flagLettersOutsideAFlagShowTheirCode() {
        val letter = "\uDB40\uDC67"
        val end = "\uDB40\uDC7F"
        val flag = "\uD83C\uDFF4"
        assertEquals("$flag⟨U+E0067⟩", RequestText.toVisible(flag + letter))
        assertEquals("$flag⟨U+E007F⟩", RequestText.toVisible(flag + end))
        assertEquals("a⟨U+E0067⟩⟨U+E007F⟩", RequestText.toVisible("a$letter$end"))
        assertEquals("$flag⟨U+E0067 × 7⟩⟨U+E007F⟩", RequestText.toVisible(flag + letter.repeat(7) + end))
    }

    @Test fun aLongVariedRunOfFlagLettersStaysFast() {
        val letters = "\uDB40\uDC67\uDB40\uDC68".repeat(100_000)
        val startedNs = System.nanoTime()
        assertEquals("⟨U+E0067⟩⟨U+E0068⟩".repeat(100_000), RequestText.toVisible(letters))
        assertTrue(System.nanoTime() - startedNs < 10_000_000_000)
    }

    @Test fun aLetterStyleWithNoLetterToChangeShowsItsCode() {
        assertEquals("a⟨U+E0100⟩", RequestText.toVisible("a\uDB40\uDD00"))
        assertEquals("葛\uDB40\uDD00⟨U+E0100⟩", RequestText.toVisible("葛\uDB40\uDD00\uDB40\uDD00"))
    }

    @Test fun aLongRunShowsItsLength() {
        assertEquals("a⟨U+200B × 500⟩b", RequestText.toVisible("a" + "\u200B".repeat(500) + "b"))
        assertEquals("a\n⟨U+000A × 200⟩\nb", RequestText.toVisible("a" + "\n".repeat(200) + "b"))
        assertEquals("a\n⟨U+000A × 6⟩\nb", RequestText.toVisible("a" + "\n \t".repeat(5) + "\nb"))
        assertEquals("a⟨U+0020 × 300⟩b", RequestText.toVisible("a" + " ".repeat(300) + "b"))
        assertEquals("a⟨U+00A0 × 41⟩b", RequestText.toVisible("a" + "\u00A0".repeat(41) + "b"))
        assertEquals("a" + " ".repeat(40) + "b", RequestText.toVisible("a" + " ".repeat(40) + "b"))
    }

    @Test fun everyPartOfARequestIsShown() {
        val description = Description("Tap \u202EOK", listOf("To" to "Alex\nBank", "Message" to "one\ntwo\u200B"))
        val shown = Description("Tap ⟨U+202E⟩OK", listOf("To" to "Alex⟨U+000A⟩Bank", "Message" to "one\ntwo⟨U+200B⟩"))
        val request = request("a\u202Eb", description, listOf(RequestStep(2, description, "c\u202Ed"), RequestStep(4, null, "e")), MessagingAct.Tap("Chat\u202E", null, "hi\u202E", "Send\u202E"))
            .copy(why = "w\u202E", provenance = "p\u202E", viewPath = "/a\u202E\nb")
        val visible = RequestText.toVisible(request)
        assertEquals("a⟨U+202E⟩b", visible.action)
        assertEquals(shown, visible.description)
        assertEquals(listOf(RequestStep(2, shown, "c⟨U+202E⟩d"), RequestStep(4, null, "e")), visible.steps)
        assertEquals(MessagingAct.Tap("Chat⟨U+202E⟩", null, "hi⟨U+202E⟩", "Send⟨U+202E⟩"), visible.messagingAct)
        assertEquals("w⟨U+202E⟩", visible.why)
        assertEquals("p⟨U+202E⟩", visible.provenance)
        assertEquals("/a⟨U+202E⟩⟨U+000A⟩b", visible.viewPath)
    }
}
