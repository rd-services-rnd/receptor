package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.notify.toWantedText
import app.receptor.broker.ui.screens.abilities.toRequestTitle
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
}
