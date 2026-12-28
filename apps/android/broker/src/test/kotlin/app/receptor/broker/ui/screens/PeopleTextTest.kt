package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals

class PeopleTextTest {
    @Test
    fun `the intro says only that texts and calls go to these people`() {
        assertEquals(
            "Calls through Receptor go only to these people.",
            StringsXml.getText(R.string.abilities_people_intro),
        )
    }

    @Test
    fun `the scope line says People doesn't limit what an agent types in a messaging app`() {
        assertEquals(
            "This doesn't limit what an agent types in a messaging app you allowed.",
            StringsXml.getText(R.string.abilities_people_scope),
        )
    }

    @Test
    fun `the empty state is only that no one is added`() {
        assertEquals("No one yet.", StringsXml.getText(R.string.abilities_people_empty))
    }
}
