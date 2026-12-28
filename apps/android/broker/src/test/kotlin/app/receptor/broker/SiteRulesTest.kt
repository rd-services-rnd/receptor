package app.receptor.broker

import app.receptor.broker.risk.SiteRules
import receptor.core.audit.AuditAction
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.wire.EgressAskOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SiteRulesTest {
    private fun pattern(raw: String) = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    @Test fun allowingAndBlockingKeepListsDisjointAndAuditEveryChange() {
        var allowed = emptyList<SitePattern>()
        var blocked = emptyList<SitePattern>()
        val events = mutableListOf<Pair<AuditAction, String>>()
        val tx: (() -> Boolean) -> Boolean = { it() }
        val record: (AuditAction, String) -> Unit = { a, d -> events += a to d }

        val github = pattern("api.github.com")
        assertTrue(SiteRules.allow(tx, { allowed }, { allowed = it }, { blocked }, { blocked = it }, record, listOf(github)))
        assertEquals(listOf(github), allowed)
        assertEquals(listOf(AuditAction.SITE_ALLOW to "api.github.com"), events)

        events.clear()
        assertFalse(SiteRules.allow(tx, { allowed }, { allowed = it }, { blocked }, { blocked = it }, record, listOf(github)))
        assertEquals(emptyList(), events)

        assertTrue(SiteRules.block(tx, { allowed }, { allowed = it }, { blocked }, { blocked = it }, record, github))
        assertEquals(emptyList(), allowed)
        assertEquals(listOf(github), blocked)
        assertEquals(listOf(AuditAction.SITE_BLOCK to "api.github.com", AuditAction.SITE_REMOVE to "api.github.com"), events)

        events.clear()
        assertTrue(SiteRules.removeBlocked(tx, { blocked }, { blocked = it }, record, github))
        assertEquals(emptyList(), blocked)
        assertEquals(listOf(AuditAction.SITE_UNBLOCK to "api.github.com"), events)
    }

    @Test fun `a site approval cannot remove a block added before its write`() {
        val site = pattern("notes.example.test")
        var allowed = emptyList<SitePattern>()
        var blocked = emptyList<SitePattern>()
        val result = SiteRules.approveRequest(
            transaction = { write ->
                blocked = listOf(site)
                write()
            },
            readAllowed = { allowed },
            saveAllowed = { allowed = it },
            readBlocked = { blocked },
            saveBlocked = { blocked = it },
            record = { _, _ -> },
            pattern = site,
            checkRequest = { _, currentBlocks ->
                if (site in currentBlocks) EgressAskOutcome.BLOCKED_LIST else EgressAskOutcome.ALLOWED
            },
        )
        assertEquals(EgressAskOutcome.BLOCKED_LIST, result.outcome)
        assertEquals(listOf(site), blocked)
        assertEquals(emptyList(), allowed)
    }

    @Test fun unblockingNeedsFingerprintOnlyWhenAnAllowedRuleMatchesTheSite() {
        val allowed = listOf(pattern("*.example.com"))
        assertTrue(SiteRules.needsFingerprintToUnblock(allowed, pattern("ads.example.com")))
        assertFalse(SiteRules.needsFingerprintToUnblock(allowed, pattern("httpbin.org")))
    }

    @Test fun `unblocking a wildcard requires a fingerprint when it covers an allowed host`() {
        val blocked = pattern("*.example.com")
        assertTrue(SiteRules.needsFingerprintToUnblock(listOf(pattern("api.example.com")), blocked))
        assertTrue(SiteRules.needsFingerprintToUnblock(listOf(pattern("*.api.example.com")), blocked))
        assertFalse(SiteRules.needsFingerprintToUnblock(listOf(pattern("example.com")), blocked))
        assertFalse(SiteRules.needsFingerprintToUnblock(listOf(pattern("api.example.com:8080")), blocked))
    }

    @Test fun `unblocking both default ports requires a fingerprint when port 80 is allowed`() {
        val allowed = listOf(pattern("example.com:80"))
        assertTrue(SiteRules.needsFingerprintToUnblock(allowed, pattern("example.com")))
    }

    @Test fun `allowing adds new sites and unblocks blocked ones in one transaction with audit entries`() {
        val github = pattern("api.github.com")
        val wiki = pattern("en.wikipedia.org")
        val pypi = pattern("pypi.org")
        val npm = pattern("registry.npmjs.org")
        var allowed = listOf(github)
        var blocked = listOf(pypi, pattern("ads.example.com"))
        val events = mutableListOf<Pair<AuditAction, String>>()
        var transactions = 0
        var allowedSaves = 0
        var blockedSaves = 0

        val changed = SiteRules.allow(
            transaction = { write ->
                transactions++
                write()
            },
            readAllowed = { allowed },
            saveAllowed = {
                allowedSaves++
                allowed = it
            },
            readBlocked = { blocked },
            saveBlocked = {
                blockedSaves++
                blocked = it
            },
            record = { action, detail -> events += action to detail },
            patterns = listOf(wiki, github, pypi, npm, pattern("EN.wikipedia.org")),
        )

        assertTrue(changed)
        assertEquals(1, transactions)
        assertEquals(1, allowedSaves)
        assertEquals(1, blockedSaves)
        assertEquals(listOf(github, wiki, pypi, npm), allowed)
        assertEquals(listOf(pattern("ads.example.com")), blocked)
        assertEquals(
            listOf(
                AuditAction.SITE_ALLOW to "en.wikipedia.org",
                AuditAction.SITE_ALLOW to "pypi.org",
                AuditAction.SITE_UNBLOCK to "pypi.org",
                AuditAction.SITE_ALLOW to "registry.npmjs.org",
            ),
            events,
        )
    }

    @Test fun `allowing skips writing when the batch is empty or every site is already allowed`() {
        val github = pattern("api.github.com")
        var allowed = listOf(github)
        val events = mutableListOf<Pair<AuditAction, String>>()
        var transactions = 0
        var allowedSaves = 0
        var blockedSaves = 0

        assertFalse(
            SiteRules.allow(
                transaction = { write -> transactions++; write() },
                readAllowed = { allowed },
                saveAllowed = { allowedSaves++; allowed = it },
                readBlocked = { emptyList() },
                saveBlocked = { blockedSaves++ },
                record = { a, d -> events += a to d },
                patterns = emptyList(),
            ),
        )
        assertFalse(
            SiteRules.allow(
                transaction = { write -> transactions++; write() },
                readAllowed = { allowed },
                saveAllowed = { allowedSaves++; allowed = it },
                readBlocked = { emptyList() },
                saveBlocked = { blockedSaves++ },
                record = { a, d -> events += a to d },
                patterns = listOf(pattern("API.github.com")),
            ),
        )
        assertEquals(0, allowedSaves)
        assertEquals(0, blockedSaves)
        assertEquals(emptyList(), events)
        assertEquals(1, transactions)
    }

    @Test fun `allowing unblocks a site in both lists without adding a duplicate`() {
        val pypi = pattern("pypi.org")
        var allowed = listOf(pypi)
        var blocked = listOf(pypi)
        val events = mutableListOf<Pair<AuditAction, String>>()
        var allowedSaves = 0

        val changed = SiteRules.allow(
            transaction = { it() },
            readAllowed = { allowed },
            saveAllowed = { allowedSaves++; allowed = it },
            readBlocked = { blocked },
            saveBlocked = { blocked = it },
            record = { a, d -> events += a to d },
            patterns = listOf(pypi),
        )

        assertTrue(changed)
        assertEquals(0, allowedSaves)
        assertEquals(listOf(pypi), allowed)
        assertEquals(emptyList(), blocked)
        assertEquals(listOf(AuditAction.SITE_UNBLOCK to "pypi.org"), events)
    }
}
