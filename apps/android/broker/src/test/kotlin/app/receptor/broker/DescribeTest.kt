package app.receptor.broker

import app.receptor.broker.commands.Describe
import kotlin.test.Test
import kotlin.test.assertEquals

class DescribeTest {
    @Test fun `a web address an app is given reads as a link`() {
        assertEquals("Link" to "https://example.com/a", Describe.toIntentDataField("https://example.com/a", "Browser"))
        assertEquals("Link" to "HTTP://example.com", Describe.toIntentDataField("HTTP://example.com", "Browser"))
    }

    @Test fun `anything else an app is given names the app it goes to`() {
        assertEquals("Data passed to Mail" to "mailto:bob@example.com", Describe.toIntentDataField("mailto:bob@example.com", "Mail"))
    }
}
