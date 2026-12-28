package app.receptor.uikit.page

import kotlin.test.Test
import kotlin.test.assertEquals

class WrappingNameTest {
    @Test fun aNameMayWrapAfterEachDotAndUnderscoreOnly() {
        assertEquals(
            listOf("android.", "permission.", "POST_", "NOTIFICATIONS"),
            toWrappingName("android.permission.POST_NOTIFICATIONS").split('\u200B'),
        )
    }
}
