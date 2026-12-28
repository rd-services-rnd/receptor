package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals

class MessagesCopyTest {
    @Test fun `the messages ability is named after calls alone`() {
        assertEquals(
            mapOf(
                "abilities_messages_title" to "Calls",
                "abilities_messages_line" to "Check, make and end calls",
                "abilities_messages_reads" to "Call state",
                "abilities_messages_shares" to "see when a call is in progress",
                "abilities_messages_acts" to "Hang up",
                "abilities_messages_asks" to "Calling People",
            ),
            StringsXml.texts.filterKeys { it.startsWith("abilities_messages_") },
        )
    }
}
