package receptor.core.android

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DefaultBrowserTest {
    @Test fun `the owner's own browser is used when Android names one`() {
        assertEquals("com.example.browser", DefaultBrowser.find("com.example.browser"))
    }

    @Test fun `Android's list of apps isn't a browser`() {
        assertNull(DefaultBrowser.find("android"))
        assertNull(DefaultBrowser.find(null))
    }
}
