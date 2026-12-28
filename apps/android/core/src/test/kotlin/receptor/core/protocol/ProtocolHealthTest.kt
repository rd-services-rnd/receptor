package receptor.core.protocol

import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.auth.Connection
import receptor.core.connection.ConnectionHealth
import receptor.core.connection.ConnectionHealthPage
import receptor.core.connection.PhoneRefusal
import receptor.core.connection.SignInHealth
import receptor.core.connection.SignInState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProtocolHealthTest {
    private fun listNames(descriptor: SerialDescriptor): List<String> = (0 until descriptor.elementsCount).map(descriptor::getElementName)

    private val unusedConnection = Connection("abcd2345", "rc_client", "rc_client", "https://claude.ai/cb", "rg_grant", 1_000, 1_000)

    @Test fun eachConnectionCarriesExactlyTheFieldsInTheProtocolFile() {
        assertEquals(ProtocolHealth.listTexts("connectionFields"), listNames(ConnectionHealth.serializer().descriptor))
    }

    @Test fun aSignInCarriesExactlyTheFieldsInTheProtocolFile() {
        assertEquals(ProtocolHealth.listTexts("signInFields"), listNames(SignInHealth.serializer().descriptor))
    }

    @Test fun theSignInStatesAreExactlyThoseInTheProtocolFile() {
        assertEquals(ProtocolHealth.listTexts("signInStates"), listNames(SignInState.serializer().descriptor))
    }

    @Test fun aSignInEndsSoonWithinTheDaysInTheProtocolFile() {
        assertEquals(ProtocolHealth.getInt("endsSoonDays"), SignInHealth.ENDS_SOON_DAYS)
    }

    @Test fun theRefusalsThePhoneNamesAreExactlyThoseInTheProtocolFileAndNoneIsTheRelays() {
        val phone = listNames(PhoneRefusal.serializer().descriptor)
        assertEquals(ProtocolHealth.listTexts("phoneRefusals"), phone)
        assertTrue(ProtocolHealth.listTexts("relayRefusals").none { it in phone })
    }

    @Test fun aConnectionTheRelayReadsHasEveryFieldInTheProtocolFileWithItsNullsWrittenOut() {
        val signIn = SignInHealth.build(unusedConnection, isSignedIn = false, refreshExpiresMs = null, nowMs = 5_000)
        val page = ConnectionHealthPage(listOf(ConnectionHealth.build(ConnectionHealth.Facts(unusedConnection, agent = null, isPaused = false, signIn), callsToday = 0)))
        val connection = page.toJson().getValue("connections").jsonArray.single().jsonObject
        assertEquals(ProtocolHealth.listTexts("connectionFields"), connection.keys.toList())
        assertEquals(ProtocolHealth.listTexts("signInFields"), connection.getValue("signIn").jsonObject.keys.toList())
        assertEquals(listOf("client", "mode", "signedInMs", "lastGoodCallMs", "lastRefusal"), connection.filterValues { it == JsonNull }.keys.toList())
        assertEquals("signed_out", connection.getValue("signIn").jsonObject.getValue("state").jsonPrimitive.content)
        assertEquals("signin_unfinished", connection.getValue("signIn").jsonObject.getValue("reason").jsonPrimitive.content)
    }
}
