package receptor.core.modules.screen

import receptor.core.modules.screen.ScreenReply.SetupStatus.AvoidList
import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenSetupTest {
    @Test fun `only a saved list finishes Screen's setup`() {
        assertEquals(ScreenSetup.FINISHED, ScreenSetup.from(AvoidList.SAVED))
        assertEquals(ScreenSetup.NEEDS_AVOID_LIST, ScreenSetup.from(AvoidList.NOT_SAVED))
        assertEquals(ScreenSetup.NEEDS_AVOID_LIST, ScreenSetup.from(AvoidList.UNREADABLE))
    }
}
