package app.receptor.broker

import app.receptor.broker.apps.toText
import receptor.core.audit.AppRemoval
import kotlin.test.Test
import kotlin.test.assertEquals

class AppRemovalTextTest {
    private fun text(id: Int) = StringsXml.getText(id).format("Photos")

    @Test fun askingAgainAboutADeclinedAppIsRecordedAsAskingAgain() {
        val text = AppRemoval.toAppRemoval(isAllowed = false).toText()
        assertEquals("Ask about Photos again", text(text.button))
        assertEquals("Set Photos to ask again", text(AppRemoval.toAppRemoval(AppRemoval.ASK_AGAIN.outcome).toText().line))
    }

    @Test fun removingAnAllowedAppIsRecordedAsTakingItOffTheList() {
        val text = AppRemoval.toAppRemoval(isAllowed = true).toText()
        assertEquals("Remove from allowed apps", text(text.button))
        assertEquals("Removed Photos from allowed apps", text(AppRemoval.toAppRemoval(AppRemoval.OFF_ALLOWED_LIST.outcome).toText().line))
    }
}
