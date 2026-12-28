package receptor.server.direct

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertEquals

class AddressCheckTest {
    @Test fun distinguishesMissingNamesFromFailedHandshakesAndUnansweredRequests() {
        assertEquals(AddressCheck.DNS, AddressCheck.classify(UnknownHostException()))
        assertEquals(AddressCheck.TLS, AddressCheck.classify(SSLHandshakeException("")))
        assertEquals(AddressCheck.NO_ANSWER, AddressCheck.classify(SocketTimeoutException()))
    }
}
