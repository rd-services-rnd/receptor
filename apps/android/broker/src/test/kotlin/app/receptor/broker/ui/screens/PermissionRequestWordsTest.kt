package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.notify.toWantedText
import app.receptor.broker.ui.screens.abilities.toAccessThenShare
import app.receptor.broker.ui.screens.abilities.toAndroidAccessTitle
import app.receptor.broker.ui.screens.abilities.toRequestTitle
import app.receptor.broker.ui.screens.abilities.toShareTitle
import receptor.core.abilities.AbilityId
import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertEquals

class PermissionRequestWordsTest {
    private val getText: (Int, List<Any>) -> String = { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    private fun list(vararg ids: AbilityId) = ids.map { requireNotNull(Abilities.find(it, Features.BASE)) }

    @Test fun `a request says who wants what, on the page and in the notification`() {
        assertEquals("Claude wants to see your screen time", toRequestTitle("Claude", list(AbilityId.USAGE), getText))
        assertEquals("Wants to see your screen time", toWantedText(list(AbilityId.USAGE), getText))
        assertEquals("Claude wants to use App usage and Health", toRequestTitle("Claude", list(AbilityId.USAGE, AbilityId.HEALTH), getText))
        assertEquals("Wants to use Health", toWantedText(list(AbilityId.HEALTH), getText))
    }

    @Test fun `asking for Android's permission names only what Receptor would do with it`() {
        val contacts = list(AbilityId.CONTACTS)
        assertEquals("Let Receptor read your contacts and calendar?", toAndroidAccessTitle(contacts, canChange = false, getText))
        assertEquals("Let Receptor use Contacts and calendar?", toAndroidAccessTitle(contacts, canChange = true, getText))
        assertEquals("Let Receptor see your screen time?", toAndroidAccessTitle(list(AbilityId.USAGE), canChange = false, getText))
        assertEquals("Let Receptor use Calls?", toAndroidAccessTitle(list(AbilityId.MESSAGES), canChange = false, getText))
        assertEquals("Let Receptor use Location and Health?", toAndroidAccessTitle(list(AbilityId.LOCATION, AbilityId.HEALTH), canChange = false, getText))
    }

    @Test fun `asking for Android's permission says that sharing is a second choice about one agent`() {
        assertEquals(
            "First, give Receptor access on this phone. Then choose whether to share your contacts and calendar with Claude.",
            toAccessThenShare("Claude", list(AbilityId.CONTACTS), getText),
        )
        assertEquals(
            "First, give Receptor access on this phone. Then choose whether to share your location with Claude.",
            toAccessThenShare("Claude", list(AbilityId.LOCATION), getText),
        )
    }

    @Test fun `sharing asks a different question from Android's permission`() {
        assertEquals("Share contacts and calendar with Claude?", toShareTitle("Claude", list(AbilityId.CONTACTS), getText))
        assertEquals("Share screen time with Claude?", toShareTitle("Claude", list(AbilityId.USAGE), getText))
        assertEquals("Share health and location with Claude?", toShareTitle("Claude", list(AbilityId.HEALTH, AbilityId.LOCATION), getText))
    }
}
