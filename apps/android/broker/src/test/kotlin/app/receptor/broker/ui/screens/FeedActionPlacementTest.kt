package app.receptor.broker.ui.screens

import androidx.compose.ui.unit.dp
import app.receptor.broker.ui.screens.activity.isFeedActionBelow
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeedActionPlacementTest {
    @Test fun `a short action stays beside its line`() {
        assertFalse(isFeedActionBelow(actionWidth = 96.dp, rowWidth = 380.dp))
    }

    @Test fun `an action that fills half the row still stays beside its line`() {
        assertFalse(isFeedActionBelow(actionWidth = 190.dp, rowWidth = 380.dp))
    }

    @Test fun `an action naming a long site goes below its line so the text keeps its width`() {
        assertTrue(isFeedActionBelow(actionWidth = 191.dp, rowWidth = 380.dp))
    }
}
