package app.receptor.uikit.fingerprint

import receptor.core.approval.FingerprintError
import kotlin.test.Test
import kotlin.test.assertEquals

class FingerprintErrorInputTest {
    @Test fun `Android error codes keep their classification`() {
        val known = mapOf(
            10 to FingerprintError.USER_CANCELLED,
            5 to FingerprintError.CANCELLED,
            13 to FingerprintError.NEGATIVE_BUTTON,
            7 to FingerprintError.LOCKOUT,
            9 to FingerprintError.LOCKOUT_PERMANENT,
            11 to FingerprintError.NO_BIOMETRICS,
        )
        for (code in (-20..40).toList() + listOf(Int.MIN_VALUE, Int.MAX_VALUE)) {
            assertEquals(known[code] ?: FingerprintError.OTHER, parseFingerprintError(code), "$code")
        }
    }
}
