package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText

class OutboundInputTest {
    @Test fun keepsRecipientsTextWhitespaceAndMissingArgumentErrors() {
        val table = CaseTable("command", "arguments")
        val words = listOf(emptyList(), listOf(""), listOf(" Pat "), listOf("+61400000000"), listOf("notification-id", ""),
            listOf("Pat", " \t "), listOf("Pat", "one", "two"), listOf("Pat", "", "two"), listOf("", "text"), listOf("Pat", "line\nbreak", "“text”"))
        for (kind in listOf("sms-check", "sms-run", "call", "reply")) for (values in words) {
            val args = Args.parse(values, emptyList())
            val input = when (kind) {
                "call" -> OutboundInput.parseDial(args) {}
                "reply" -> OutboundInput.parseReply(args) {}
                else -> OutboundInput.parseSms(args) {}
            }
            val recipient = when (input) {
                is OutboundInput.Dial -> input.recipient
                is OutboundInput.Reply -> input.recipient
                is OutboundInput.Sms -> input.recipient
            }
            val message = when (input) {
                is OutboundInput.Dial -> null
                is OutboundInput.Reply -> input.message
                is OutboundInput.Sms -> input.message
            }
            val target = snapshot { recipient.value.getOrThrow() }
            val text = if (message == null) "" else snapshot {
                if (kind == "sms-check") message.requireForCheck() else message.value.getOrThrow()
            }
            val description = recipient.description + "/" + message?.description.orEmpty()
            table.add("recipient: $target\nmessage: $text\ndescription: $description", kind, values)
        }
        ExpectedText.requireMatch(this, "outbound-input.txt", table.render())
    }

    @Test fun recordsKeptRecipientAndMessageFailuresWithoutTheirText() {
        val events = mutableListOf<String>()
        val sms = OutboundInput.parseSms(Args.parse(emptyList(), emptyList()), events::add)
        assertEquals(true, sms.recipient.value.isFailure)
        assertEquals(true, sms.message.value.isFailure)
        OutboundInput.parseReply(Args.parse(listOf("notification", " "), emptyList()), events::add)
        assertEquals(List(3) { "Invalid command arguments" }, events)
    }

    private fun snapshot(block: () -> String): String = try {
        block()
    } catch (failure: Exception) {
        listOfNotNull(failure.javaClass.simpleName, (failure as? CommandFailure)?.code?.let { "exit $it" }, failure.message).joinToString(": ")
    }
}
