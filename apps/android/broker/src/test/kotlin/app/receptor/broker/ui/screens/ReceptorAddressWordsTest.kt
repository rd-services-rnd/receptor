package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReceptorAddressWordsTest {
    @Test fun noTextTheOwnerReadsCallsTheReceptorAddressTheRelay() {
        val texts = StringsXml.texts + StringsXml.textsFromApi36
        val calling = texts.filterValues { it.contains("relay", ignoreCase = true) }
        assertTrue(calling.isEmpty(), calling.keys.toString())
    }

    @Test fun addressFailuresNameTheAddressOrReceptorServers() {
        assertEquals("Couldn't reach the Receptor address. Try again.", StringsXml.getText(R.string.connect_gateway_code_failed))
        assertEquals("Can't reach the Receptor address.", StringsXml.getText(R.string.connect_relay_unreachable))
        assertEquals("can't reach Receptor's servers", StringsXml.getText(R.string.settings_check_address_no_relay))
        assertEquals("This phone isn't set up any more. Remove it, then set it up again.", StringsXml.getText(R.string.connect_gateway_unknown_phone))
    }

    @Test fun theStatusLinesSayWhatIsHappeningWithoutNamingARelay() {
        assertEquals("Getting a code…", StringsXml.getText(R.string.connect_gateway_asking))
        assertEquals("Receptor address: connecting", StringsXml.getText(R.string.settings_check_address_connecting).format("Receptor address"))
        assertEquals("Remove this phone from Receptor?", StringsXml.getText(R.string.connect_hosted_give_up_title))
        assertEquals("Couldn't reach Receptor's servers to remove this phone. Try again.", StringsXml.getText(R.string.connect_hosted_give_up_failed))
    }

    @Test fun theSettingsDataLineNamesWhoCanReadSharedData() {
        assertEquals(
            "The only recipient is the agent’s AI service. With a Receptor address, Receptor and Cloudflare can also read the data.",
            StringsXml.getText(R.string.settings_about_data_sent),
        )
    }
}
