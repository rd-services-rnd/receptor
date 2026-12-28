package receptor.server.hosted

import receptor.core.remote.RelayPhoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class EnrolledPhoneTest {
    @Test fun `the relay's phone id is read once, and an unreadable one leaves one log line`() {
        val log = mutableListOf<String>()
        assertEquals(EnrolledPhone.Known(RelayPhoneId.parse("0123456789ab")), EnrolledPhone.parse("0123456789ab", log::add))
        for (id in listOf("", "unknown", "0123456789AB", "0123456789abc")) assertEquals(EnrolledPhone.Unreadable, EnrolledPhone.parse(id, log::add), id)
        assertEquals(List(4) { "Hosted enrolment id unreadable" }, log)
    }
}
