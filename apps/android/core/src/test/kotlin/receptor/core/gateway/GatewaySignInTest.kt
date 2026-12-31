package receptor.core.gateway

import kotlinx.serialization.json.JsonObject
import receptor.core.ReceptorJson
import receptor.core.connection.HostedKind
import receptor.core.wire.RuntimeHeartbeat
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GatewaySignInTest {
    private val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
    private val grantText = "user_owner1.${"c".repeat(64)}"
    private val grant = GatewayGrant.parse(grantText)!!
    private val account = assertNotNull(GatewayAccount.parse("owner@example.com"))
    private val signatureText = "A".repeat(85) + "Q"
    private val startedAtMs = 1_000_000L
    private val confirming = GatewaySignIn.Confirming(grant, verifier, account, startedAtMs, receivedAtMs = startedAtMs + 60_000L)

    private fun link(grant: String? = grantText, account: String? = "owner%40example.com", signature: String? = signatureText): String =
        "app.receptor.broker://enrol?" + listOfNotNull(grant?.let { "enrolGrant=$it" }, account?.let { "account=$it" }, signature?.let { "signature=$it" }).joinToString("&")

    @Test
    fun `the challenge is the base64url SHA-256 of the verifier, as RFC 7636 gives it`() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", GatewaySignIn.buildChallenge(verifier))
    }

    @Test
    fun `the sign-in address is the enrol page, and says this app asks about other phones itself`() {
        assertEquals(
            "https://mcp.example.test/enrol?challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&joinsAgents=true",
            GatewaySignIn.buildSignInUrl("https://mcp.example.test/", GatewaySignIn.start(verifier, startedAtMs)),
        )
    }

    @Test
    fun `a verifier that isn't 32 bytes in base64url can't start a sign-in`() {
        for (bad in listOf("", "short", verifier + "a", verifier.dropLast(1) + "+")) assertFailsWith<IllegalArgumentException> { GatewaySignIn.start(bad, startedAtMs) }
    }

    @Test
    fun `a grant is an account id and 32 bytes of hex, and nothing else parses`() {
        assertEquals(grantText, grant.value)
        for (bad in listOf(null, "", "user_owner1.${"C".repeat(64)}", "user.owner1.${"c".repeat(64)}", "c".repeat(64), "$grantText\n", ".${"c".repeat(64)}")) {
            assertNull(GatewayGrant.parse(bad), bad.toString())
        }
    }

    @Test
    fun `the app address gives the grant, the account and the signature of a well-formed enrol link`() {
        val parsed = assertNotNull(GatewaySignIn.parseAppAddress(link()))
        assertEquals(grant, parsed.grant)
        assertEquals(account, parsed.account)
        assertContentEquals(Base64.getUrlDecoder().decode(signatureText), parsed.signature)
    }

    @Test
    fun `the enrol link may carry its parameters in any order and encoded or not`() {
        val addresses = listOf(
            "app.receptor.broker://enrol?signature=$signatureText&account=owner%40example.com&enrolGrant=$grantText",
            "app.receptor.broker://enrol/?enrolGrant=$grantText&account=owner@example.com&signature=$signatureText",
            link(grant = grantText.replace(".", "%2E")),
            link(account = "owner%40example%2Ecom"),
            link() + "&other=1",
        )
        for (address in addresses) assertEquals(account, GatewaySignIn.parseAppAddress(address)?.account, address)
        assertEquals("a+b@example.com", GatewaySignIn.parseAppAddress(link(account = "a%2Bb%40example.com"))?.account?.value)
    }

    @Test
    fun `an enrol link with a missing, repeated or malformed grant, account or signature gives nothing`() {
        val badGrants = listOf("", "user_owner1.${"C".repeat(64)}", "$grantText%0A", "short")
        val badAccounts = listOf("", "owner", "a%40", "owner%0A%40example.com", "owner%E2%80%AE%40example.com", "%40" + "a".repeat(300), "a%20b%40example.com", "%C3%BCn%C3%AF%40ex%C3%A4mple.com")
        val badSignatures = listOf("", signatureText.dropLast(1), signatureText + "A", signatureText.dropLast(1) + "B", signatureText.dropLast(1) + "=", signatureText.replaceFirst("A", "+"))
        val refused = buildList {
            add(link(grant = null))
            add(link(account = null))
            add(link(signature = null))
            add("app.receptor.broker://enrol?enrolGrant=$grantText")
            add(link() + "&enrolGrant=$grantText")
            add(link() + "&account=owner%40example.com")
            add(link() + "&signature=$signatureText")
            badGrants.forEach { add(link(grant = it)) }
            badAccounts.forEach { add(link(account = it)) }
            badSignatures.forEach { add(link(signature = it)) }
        }
        for (address in refused) assertNull(GatewaySignIn.parseAppAddress(address), address)
    }

    @Test
    fun `a link that names its grant as grant gives nothing`() {
        val misnamed = "app.receptor.broker://enrol?grant=$grantText&account=owner%40example.com&signature=$signatureText"
        assertNull(GatewaySignIn.parseAppAddress(misnamed))
        assertNull(GatewaySignIn.parseAppAddress(misnamed.replace("grant=$grantText", "grant=$grantText&other=1")))
    }

    @Test
    fun `an enrol link names its grant enrolGrant`() {
        val address = link()
        val names = address.substringAfter('?').split('&').map { it.substringBefore('=') }
        assertEquals(listOf("enrolGrant", "account", "signature"), names)
    }

    @Test
    fun `every app address that gives no link is still an app address, so the caller can refuse it`() {
        val unreadable = listOf(
            "app.receptor.broker://enrol?enrolGrant=a b", "app.receptor.broker://enrol?grant=$grantText", link(grant = null), link(account = "owner"),
            link(signature = signatureText.dropLast(1)), link().replace("//enrol", "//enrol/more"), link().replace("//enrol", "//enrolx"),
        )
        for (address in unreadable) {
            assertEquals(true, GatewaySignIn.isAppAddress(address), address)
            assertNull(GatewaySignIn.parseAppAddress(address), address)
        }
    }

    @Test
    fun `the log line for an unreadable link is one stable line`() {
        assertEquals("Gateway sign-in link refused: the link could not be read", GatewaySignIn.UNREADABLE_LINK_LOG_EVENT)
    }

    @Test
    fun `the app address gives nothing for any other address`() {
        val other = listOf(
            null, "", "app.receptor.broker://enrol", "https://enrol?enrolGrant=$grantText&account=owner%40example.com&signature=$signatureText",
            link().replace("//enrol", "//other"), link().replace("//enrol", "//enrol/more"), "not a uri at all",
        )
        for (address in other) assertNull(GatewaySignIn.parseAppAddress(address), address)
    }

    @Test
    fun `a sign-in is current only within the window after it started`() {
        val started = GatewaySignIn.start(verifier, startedAtMs)
        assertEquals(true, started.isCurrentAt(startedAtMs))
        assertEquals(true, started.isCurrentAt(startedAtMs + GatewaySignIn.SIGN_IN_WINDOW_MS - 1))
        assertEquals(false, started.isCurrentAt(startedAtMs + GatewaySignIn.SIGN_IN_WINDOW_MS))
        assertEquals(false, started.isCurrentAt(startedAtMs - 1))
    }

    @Test
    fun `a confirming sign-in ends ten minutes after its link arrived, as it does on the server`() {
        val endsAtMs = confirming.receivedAtMs + 10 * 60_000L
        assertEquals(endsAtMs, confirming.endsAtMs)
        assertEquals(true, confirming.isCurrentAt(confirming.receivedAtMs))
        assertEquals(true, confirming.isCurrentAt(endsAtMs - 1))
        assertEquals(false, confirming.isCurrentAt(endsAtMs))
        assertEquals(false, confirming.isCurrentAt(startedAtMs - 1))
    }

    @Test
    fun `a link that arrived late never outlasts the sign-in it answers`() {
        val late = confirming.copy(receivedAtMs = startedAtMs + GatewaySignIn.SIGN_IN_WINDOW_MS - 60_000L)
        assertEquals(startedAtMs + GatewaySignIn.SIGN_IN_WINDOW_MS, late.endsAtMs)
    }

    @Test
    fun `a confirming sign-in stored without the time its link arrived counts from its start`() {
        val stored = """{"pendingGrant":"$grantText","verifier":"$verifier","account":"owner@example.com","startedAtMs":$startedAtMs}"""
        assertEquals(confirming.copy(receivedAtMs = startedAtMs), GatewaySignIn.parseStored(stored) { error(it) })
    }

    @Test
    fun `a confirming sign-in becomes granted with its own grant and verifier`() {
        assertEquals(GatewaySignIn.Granted(grant, verifier), confirming.toGranted())
    }

    @Test
    fun `stored state reads back as written, and the Shell is given only a granted sign-in`() {
        val failures = mutableListOf<String>()
        val states = listOf(GatewaySignIn.None, GatewaySignIn.start(verifier, startedAtMs), confirming, GatewaySignIn.Granted(grant, verifier))
        for (state in states) assertEquals(state, GatewaySignIn.parseStored(state.toStored(), failures::add))
        assertEquals(emptyList(), failures)
        assertEquals("", GatewaySignIn.None.toShellCopy())
        assertEquals("", GatewaySignIn.start(verifier, startedAtMs).toShellCopy())
        assertEquals("", confirming.toShellCopy())
        assertEquals("""{"grant":"$grantText","verifier":"$verifier"}""", GatewaySignIn.Granted(grant, verifier).toShellCopy())
    }

    @Test
    fun `a confirming sign-in is stored under a pending grant with its times, so a build that doesn't know it reads no grant`() {
        val stored = ReceptorJson.parseToJsonElement(confirming.toStored()) as JsonObject
        assertEquals(setOf("pendingGrant", "verifier", "account", "startedAtMs", "receivedAtMs"), stored.keys)
        assertEquals("""{"pendingGrant":"$grantText","verifier":"$verifier","account":"owner@example.com","startedAtMs":$startedAtMs,"receivedAtMs":${confirming.receivedAtMs}}""", stored.toString())
    }

    @Test
    fun `a granted sign-in is stored and given to the Shell with the same two fields as before`() {
        val stored = ReceptorJson.parseToJsonElement(GatewaySignIn.Granted(grant, verifier).toStored()) as JsonObject
        assertEquals(setOf("grant", "verifier"), stored.keys)
    }

    @Test
    fun `unreadable stored state reads as none and is logged once`() {
        val unreadable = listOf(
            "{", "[]", "{}", """{"verifier":"short","startedAtMs":1}""", """{"verifier":"$verifier"}""", """{"verifier":"$verifier","startedAtMs":"1"}""",
            """{"verifier":"$verifier","grant":7}""", """{"verifier":"$verifier","grant":"bad"}""",
            """{"pendingGrant":"bad","verifier":"$verifier","account":"owner@example.com","startedAtMs":1}""", """{"pendingGrant":"$grantText","verifier":"$verifier","startedAtMs":1}""",
            """{"pendingGrant":"$grantText","verifier":"$verifier","account":"owner","startedAtMs":1}""", """{"pendingGrant":"$grantText","verifier":"$verifier","account":7,"startedAtMs":1}""",
            """{"pendingGrant":"$grantText","verifier":"$verifier","account":"\u00fcn\u00ef@ex\u00e4mple.com","startedAtMs":1}""",
            """{"pendingGrant":7,"verifier":"$verifier","account":"owner@example.com","startedAtMs":1}""", """{"pendingGrant":"$grantText","verifier":"short","account":"owner@example.com","startedAtMs":1}""",
            """{"pendingGrant":"$grantText","verifier":"$verifier","account":"owner@example.com"}""",
            """{"pendingGrant":"$grantText","verifier":"$verifier","account":"owner@example.com","startedAtMs":"1"}""",
            """{"pendingGrant":"$grantText","verifier":"$verifier","account":"owner@example.com","startedAtMs":null}""",
        )
        for (text in unreadable) {
            val failures = mutableListOf<String>()
            assertEquals(GatewaySignIn.None, GatewaySignIn.parseStored(text, failures::add), text)
            assertEquals(listOf("Gateway sign-in state unreadable"), failures, text)
        }
    }

    @Test
    fun `a gateway phone is offered sign-in only while it has no address and nothing is under way`() {
        val gateway = HostedKind.Gateway("https://mcp.example.test")
        for (state in listOf(RuntimeHeartbeat.HOSTED_OFF, RuntimeHeartbeat.HOSTED_FAILED, RuntimeHeartbeat.HOSTED_GIVEN_UP)) {
            assertEquals(true, GatewaySignIn.isOffered(gateway, state, hasAddress = false), state)
            assertEquals(false, GatewaySignIn.isOffered(gateway, state, hasAddress = true), state)
        }
        for (state in listOf(RuntimeHeartbeat.HOSTED_CONNECTING, RuntimeHeartbeat.HOSTED_ASLEEP)) {
            assertEquals(false, GatewaySignIn.isOffered(gateway, state, hasAddress = false), state)
        }
    }

    @Test
    fun `a gateway phone with a granted sign-in waiting for Receptor Code is not offered sign-in while off`() {
        val gateway = HostedKind.Gateway("https://mcp.example.test")
        val granted = confirming.toGranted()
        assertEquals(false, GatewaySignIn.isOffered(gateway, RuntimeHeartbeat.HOSTED_OFF, hasAddress = false, signIn = granted))
        assertEquals(true, GatewaySignIn.isOffered(gateway, RuntimeHeartbeat.HOSTED_FAILED, hasAddress = false, signIn = granted))
        assertEquals(true, GatewaySignIn.isOffered(gateway, RuntimeHeartbeat.HOSTED_GIVEN_UP, hasAddress = false, signIn = granted))
    }

    @Test
    fun `a phone that is giving up its address is never offered sign-in`() {
        val gateway = HostedKind.Gateway("https://mcp.example.test")
        for (kind in listOf(gateway, HostedKind.Off, HostedKind.Unusable)) {
            for (state in listOf(RuntimeHeartbeat.HOSTED_OFF, RuntimeHeartbeat.HOSTED_ASLEEP, RuntimeHeartbeat.HOSTED_FAILED, RuntimeHeartbeat.HOSTED_GIVEN_UP)) {
                assertEquals(false, GatewaySignIn.isOffered(kind, state, hasAddress = false, isGivingUp = true), "$kind $state")
            }
        }
    }

    @Test
    fun `a phone that is not on the gateway may sign in`() {
        for (kind in listOf(HostedKind.Off, HostedKind.Unusable)) {
            assertEquals(true, GatewaySignIn.isOffered(kind, RuntimeHeartbeat.HOSTED_ASLEEP, hasAddress = true), kind.toString())
        }
    }
}
