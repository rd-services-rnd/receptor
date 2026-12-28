package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RedactTest {
    @Test fun hidesCodes() {
        assertEquals("Your verification code is [code hidden]. Don't share it.", Redact.codes("Your verification code is 482913. Don't share it."))
        assertEquals("[code hidden] is your Google sign-in code", Redact.codes("482 913 is your Google sign-in code"))
        assertEquals("Use [code hidden] to log in to Myki", Redact.codes("Use 4829-1311 to log in to Myki"))
        assertEquals("Your PIN is [code hidden]", Redact.codes("Your PIN is 9921"))
        assertEquals("Security code: [code hidden]", Redact.codes("Security code: G7K-29Q"))
    }

    @Test fun hidesCodesWhateverPunctuationTouchesThem() {
        assertEquals("G-[code hidden] is your Google verification code.", Redact.codes("G-482913 is your Google verification code."))
        assertEquals("Your code is:[code hidden]", Redact.codes("Your code is:482913"))
        assertEquals("[code hidden]: your login code", Redact.codes("482913: your login code"))
        assertEquals("Log in at https://example.com/[code hidden]", Redact.codes("Log in at https://example.com/482913"))
        assertEquals("Your code is [code hidden]", Redact.codes("Your code is 482\u2013913"))
    }

    @Test fun leavesDatesTimesAndPricesInAMessageAboutCodes() {
        for (text in listOf("Your code expires 21/12/2026", "Login at 2026/12/21 10:30:15", "Security deposit $1,250.00", "Code valid for 1500 mins")) {
            assertEquals(text, Redact.codes(text))
        }
    }

    @Test fun hidesACodeWhoseLabelIsInAnotherFieldShownWithIt() {
        val fields = listOf("Your verification code", null, "482913")
        assertEquals(listOf("Your verification code", null, "[code hidden]"), fields.map { Redact.codes(it, fields) })
        assertEquals("482913", Redact.codes("482913", listOf("Order", "482913")))
    }

    @Test fun findsACodeOnScreenOnlyBesideItsLabel() {
        assertEquals(listOf("482913"), Redact.findCodesBesideLabels(listOf("Your sign-in code is", "", " 482913 ", "Copy")))
        assertEquals(listOf("482 913"), Redact.findCodesBesideLabels(listOf("482 913", "is your code")))
        assertEquals(emptyList(), Redact.findCodesBesideLabels(listOf("Security", "a", "b", "c", "482913")))
        assertEquals(emptyList(), Redact.findCodesBesideLabels(listOf("Security", "2026", "0412 345 678")))
    }

    @Test fun leavesOrdinaryText() {
        val plain = "Dinner at 7 at 123 Smith St, bring $45"
        assertEquals(plain, Redact.codes(plain))
        assertEquals("Meeting moved to 1530, room 4012", Redact.codes("Meeting moved to 1530, room 4012"))
        assertEquals("Code review at [code hidden]", Redact.codes("Code review at 1530"))
    }

    @Test fun `a code would be hidden exactly when redaction changes the text`() {
        assertTrue(Redact.wouldHideCode("Your PIN is 9921"))
        assertFalse(Redact.wouldHideCode("Dinner at 7 at 123 Smith St, bring $45"))
        assertFalse(Redact.wouldHideCode(null))
    }
}

class RecentCodesTest {
    @Test fun `a login code is remembered without its expiry year`() {
        val codes = RecentCodes(receptor.core.Clock { 0 })
        codes.see("Your login code is 482913, expires 21/12/2026")
        assertTrue(codes.leaks("482913"))
        assertFalse(codes.leaks("2026"))
    }

    @Test fun `a code split from its label is remembered`() {
        val codes = RecentCodes(receptor.core.Clock { 0 })
        codes.see(listOf("Your verification code", "482913"))
        codes.seeScreen(listOf("Sign-in code", "715204"))
        assertTrue(codes.leaks("482913"))
        assertTrue(codes.leaks("715 204"))
    }

    @Test fun `mixed codes survive changes to case and spacing`() {
        val codes = RecentCodes(receptor.core.Clock { 0 })
        codes.see("Your verification code is AB12-CD34")
        assertTrue(codes.leaks("send ab12 cd34"))
        assertFalse(codes.leaks("1234"))
    }

    @Test fun `visible codes are still remembered`() {
        val before = Redact.showCodes
        try {
            Redact.showCodes = { true }
            val codes = RecentCodes(receptor.core.Clock { 0 })
            codes.see("Your login code is 482913")
            assertTrue(codes.leaks("482913"))
        } finally {
            Redact.showCodes = before
        }
    }

    @Test fun refusesRelayedCodes() {
        var now = 0L
        val codes = RecentCodes(receptor.core.Clock { now })
        codes.see("Your Google verification code is 482-913")
        codes.see("See you at 1530")
        kotlin.test.assertTrue(codes.leaks("the code is 482913"))
        kotlin.test.assertTrue(codes.leaks("4 8 2 9 1 3"))
        kotlin.test.assertFalse(codes.leaks("meet at 1530"))
        now += 31 * 60_000L
        kotlin.test.assertFalse(codes.leaks("482913"))
    }
}
