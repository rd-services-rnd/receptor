package receptor.server.hosted

import receptor.server.TemporaryHomes
import receptor.core.gateway.HostedEnrolment
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.lang.reflect.InvocationTargetException
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HostedInputBoundaryTest : TemporaryHomes() {
    private val home: File = createTestFolder("receptor-input-boundary")
    private val store = MemoryHostedStore(null)

    private fun HostedLink.invoke(name: String, types: Array<Class<*>>, values: Array<Any>, continuation: Continuation<*>): Any? {
        val method = HostedLink::class.java.getDeclaredMethod(name, *types, Continuation::class.java).apply { isAccessible = true }
        return try { method.invoke(this, *values, continuation) } catch (e: InvocationTargetException) { throw e.targetException }
    }

    @Test fun enrolmentKeepsStatusPrimitiveCoercionAndFieldOrder() = testApplication {
        var status = 200
        var text = ""
        application { routing { post("/v1/enrol") { call.respondText(text, status = HttpStatusCode.fromValue(status)) } } }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val link = HostedLink("http://localhost", HostedEnrolPass.SignIn(grantedSignInForTest), store, buildTestGatewayLink(home, scope), scope, recordFailure = {}, client = client)
        suspend fun enrol(): HostedEnrolment = suspendCoroutineUninterceptedOrReturn { continuation ->
            link.invoke("enrol", emptyArray(), emptyArray(), continuation)
        }
        try {
            for ((body, id, secret, host) in listOf(
                listOf("""{"id":"","secret":"","host":"","extra":1}""", "", "", ""),
                listOf("""{"id":1,"secret":false,"host":null}""", "1", "false", "null"),
                listOf("""{"id":"first","id":"last","secret":"s","host":"h"}""", "last", "s", "h"),
            )) {
                text = body
                assertEquals(HostedEnrolment("http://localhost", id, secret, host), enrol())
            }
            for (body in listOf("{}", """{"id":[],"secret":{},"host":[]}""", """{"id":"i"}""", """{"id":"i","secret":"s"}""")) {
                text = body
                val failure = runCatching { enrol() }.exceptionOrNull()
                assertTrue(failure is IllegalStateException)
                assertEquals("Receptor's servers couldn't set up this phone's address", failure.message)
            }
            for ((code, message) in listOf(403 to "Receptor's servers didn't accept the sign-in", 201 to "Receptor's servers couldn't set up this phone's address", 503 to "Receptor's servers couldn't set up this phone's address")) {
                status = code
                text = "invalid-json"
                assertEquals(message, runCatching { enrol() }.exceptionOrNull()?.message)
            }
        } finally { scope.cancel() }
    }
}
