package app.receptor.broker

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class NetActivityCopyTest {
    @Test fun overflowWordingNamesConnectionsWithRealPlurals() {
        assertEquals("and 1 more connection", StringsXml.getText(R.string.feed_net_more_one))
        assertEquals("and 3 more connections", StringsXml.getText(R.string.feed_net_more_other).format(3))
        assertEquals("Code made 1 connection", StringsXml.getText(R.string.feed_net_connections_one))
        assertEquals("Code made 3 connections", StringsXml.getText(R.string.feed_net_connections_other).format(3))
        assertFalse("feed_net_more" in StringsXml.texts)
    }
}
