package receptor.core.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SitePatternTest {
    private fun parseValid(raw: String): SitePattern = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    private fun parseInvalid(raw: String): SitePatternResult.Invalid = SitePattern.parse(raw) as SitePatternResult.Invalid

    @Test fun embeddedIpv4OccupiesOnlyTheLastTwoGroups() {
        for (host in listOf("::ffff:192.0.2.1", "1:2:3:4:5:6:192.0.2.1")) {
            assertTrue(parseValid("[$host]").isIpLiteral)
        }
        for (host in listOf("192.0.2.1::", "1:192.0.2.1::2", "::192.0.2.1:2", "1:2:3:4:5:192.0.2.1:6")) {
            parseInvalid("[$host]")
        }
    }

    @Test fun exactHostMatchesDefaultPortsOnlyAndNormalisesCaseAndPunycode() {
        val github = parseValid("API.GitHub.COM")
        assertEquals("api.github.com", github.canonical)
        assertFalse(github.isWildcard)
        assertFalse(github.isIpLiteral)
        assertNull(github.port)
        assertTrue(github.matches("api.github.com", 443))
        assertTrue(github.matches("API.GITHUB.COM.", 80))
        assertFalse(github.matches("api.github.com", 8443))
        assertFalse(github.matches("sub.api.github.com", 443))

        val idn = parseValid("bücher.example")
        assertEquals("xn--bcher-kva.example", idn.canonical)
        assertTrue(idn.matches("bücher.example", 443))
        assertTrue(idn.matches("xn--bcher-kva.example", 443))
    }

    @Test fun wildcardMatchesSubdomainsAtAnyDepthButNeverTheApexOrAnIp() {
        val wiki = parseValid("*.wikipedia.org")
        assertEquals("*.wikipedia.org", wiki.canonical)
        assertTrue(wiki.isWildcard)
        assertTrue(wiki.matches("en.wikipedia.org", 443))
        assertTrue(wiki.matches("a.b.wikipedia.org", 80))
        assertFalse(wiki.matches("wikipedia.org", 443))
        assertFalse(wiki.matches("evilwikipedia.org", 443))
        assertFalse(wiki.matches("en.wikipedia.org", 22))
        assertFalse(wiki.matches("1.1.1.1", 443))
    }

    @Test fun explicitPortOverridesDefaultPorts() {
        val local = parseValid("build.local:8080")
        assertEquals("build.local:8080", local.canonical)
        assertEquals(8080, local.port)
        assertTrue(local.isLocalOrTailnetName)
        assertTrue(local.matches("build.local", 8080))
        assertFalse(local.matches("build.local", 443))
        assertFalse(local.matches("build.local", 80))

        val ssh = parseValid("github.com:22")
        assertTrue(ssh.matches("github.com", 22))
        assertFalse(ssh.matches("github.com", 443))
    }

    @Test fun ipv4AndIpv6LiteralsMatchOnlyWhenTypedAsLiterals() {
        val v4 = parseValid("1.1.1.1")
        assertTrue(v4.isIpLiteral)
        assertEquals("1.1.1.1", v4.canonical)
        assertTrue(v4.matches("1.1.1.1", 443))
        assertFalse(v4.matches("1.1.1.2", 443))
        assertTrue(v4.matchesResolvedIp(byteArrayOf(1, 1, 1, 1)))
        assertFalse(v4.matchesResolvedIp(byteArrayOf(1, 1, 1, 2)))

        val v6 = parseValid("[2001:db8::1]:8443")
        assertTrue(v6.isIpLiteral)
        assertEquals(8443, v6.port)
        assertTrue(v6.matches("2001:db8::1", 8443))
        assertTrue(v6.matches("2001:0db8:0000:0000:0000:0000:0000:0001", 8443))
        assertFalse(v6.matches("2001:db8::1", 443))

        val bareV6 = parseValid("2001:db8::1")
        assertTrue(bareV6.isIpLiteral)
        assertNull(bareV6.port)
        assertTrue(bareV6.matches("2001:db8::1", 443))
    }

    @Test fun schemesPathsQueriesBareWildcardsAndBadHostsAreRefused() {
        assertEquals(SitePatternError.EMPTY, parseInvalid("   ").error)

        val scheme = parseInvalid("https://api.github.com")
        assertEquals(SitePatternError.HAS_SCHEME, scheme.error)
        assertEquals("https://", scheme.badPart)

        val path = parseInvalid("httpbin.org/anything")
        assertEquals(SitePatternError.HAS_PATH_OR_QUERY, path.error)
        assertEquals("/anything", path.badPart)

        val query = parseInvalid("example.com?a=1")
        assertEquals(SitePatternError.HAS_PATH_OR_QUERY, query.error)
        assertEquals("?a=1", query.badPart)

        assertEquals(SitePatternError.BARE_WILDCARD, parseInvalid("*").error)
        assertEquals(SitePatternError.BARE_WILDCARD, parseInvalid("*.").error)
        assertEquals(SitePatternError.INVALID_WILDCARD, parseInvalid("*github.com").error)
        assertEquals(SitePatternError.INVALID_WILDCARD, parseInvalid("a.*.github.com").error)
        assertEquals(SitePatternError.WILDCARD_ON_IP, parseInvalid("*.1.1.1.1").error)
        assertEquals(SitePatternError.WILDCARD_SINGLE_LABEL, parseInvalid("*.com").error)
        assertEquals(SitePatternError.INVALID_PORT, parseInvalid("example.com:0").error)
        assertEquals(SitePatternError.INVALID_PORT, parseInvalid("example.com:70000").error)
        assertEquals(SitePatternError.INVALID_PORT, parseInvalid("example.com:abc").error)
        assertEquals(SitePatternError.INVALID_HOST, parseInvalid("user@example.com").error)
        assertEquals(SitePatternError.INVALID_HOST, parseInvalid("bad host.com").error)
        assertEquals(SitePatternError.INVALID_HOST, parseInvalid("1.2.3.999").error)
    }

    @Test fun sharedHostingWildcardsAreFlagged() {
        assertTrue(parseValid("*.workers.dev").isSharedHostingWildcard)
        assertTrue(parseValid("*.cloudfront.net").isSharedHostingWildcard)
        assertTrue(parseValid("*.github.io").isSharedHostingWildcard)
        assertFalse(parseValid("my-app.workers.dev").isSharedHostingWildcard)
        assertFalse(parseValid("*.wikipedia.org").isSharedHostingWildcard)
        assertTrue(parseValid("workers.dev").isSharedHostingDomain)
        assertTrue(parseValid("my-app.workers.dev").isSharedHostingDomain)
        assertTrue(parseValid("user.github.io").isSharedHostingDomain)
        assertFalse(parseValid("api.github.com").isSharedHostingDomain)
        assertFalse(parseValid("1.1.1.1").isSharedHostingDomain)
    }

    @Test fun forTargetOmitsDefaultPortsAndKeepsOtherPorts() {
        assertEquals("api.github.com", SitePattern.forTarget("api.github.com", 443)?.canonical)
        assertEquals("api.github.com", SitePattern.forTarget("api.github.com", 80)?.canonical)
        assertEquals("github.com:22", SitePattern.forTarget("github.com", 22)?.canonical)
        assertNotNull(SitePattern.forTarget("2001:db8::1", 8443))
        assertNull(SitePattern.forTarget("*.github.com", 443))
        assertNull(SitePattern.forTarget("api.github.com", 0))
    }
}
