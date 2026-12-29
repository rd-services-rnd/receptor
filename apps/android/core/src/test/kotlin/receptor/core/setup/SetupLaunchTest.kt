package receptor.core.setup

import kotlin.test.Test
import kotlin.test.assertEquals

class SetupLaunchTest {
    @Test fun `a new owner, or one who stopped part-way, starts at set-up`() {
        assertEquals(SetupLaunch.OPEN_SETUP, SetupLaunch.decide(isRestored = false, isSetupDone = false, hasAgent = false))
    }

    @Test fun `an owner who finished set-up never sees it again`() {
        for (isRestored in listOf(true, false)) for (hasAgent in listOf(true, false)) {
            assertEquals(SetupLaunch.KEEP_PAGE, SetupLaunch.decide(isRestored, isSetupDone = true, hasAgent))
        }
    }

    @Test fun `an owner with an agent counts as set up, even if they never finished`() {
        for (isRestored in listOf(true, false)) {
            assertEquals(SetupLaunch.FINISH_SETUP, SetupLaunch.decide(isRestored, isSetupDone = false, hasAgent = true))
        }
    }

    @Test fun `a page restored part-way through set-up stays open`() {
        assertEquals(SetupLaunch.KEEP_PAGE, SetupLaunch.decide(isRestored = true, isSetupDone = false, hasAgent = false))
    }
}
