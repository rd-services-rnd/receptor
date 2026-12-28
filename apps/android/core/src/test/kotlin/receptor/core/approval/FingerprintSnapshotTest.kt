package receptor.core.approval

import kotlin.test.Test
import kotlin.test.assertEquals

class FingerprintSnapshotTest {
    private val phoneTexts = listOf("", "Failure", "Failure.", "Failure...", " . ", "line\nnext.", "日本語。")

    @Test fun `closing the prompt, a lockout and no fingerprint each have their own failure, whatever the phone says`() {
        val expected = mapOf(
            FingerprintError.USER_CANCELLED to FingerprintFailure.Dismissed,
            FingerprintError.CANCELLED to FingerprintFailure.Dismissed,
            FingerprintError.NEGATIVE_BUTTON to FingerprintFailure.Dismissed,
            FingerprintError.LOCKOUT to FingerprintFailure.Lockout,
            FingerprintError.LOCKOUT_PERMANENT to FingerprintFailure.Lockout,
            FingerprintError.NO_BIOMETRICS to FingerprintFailure.NoneEnrolled,
        )
        assertEquals(FingerprintError.entries.toSet() - FingerprintError.OTHER, expected.keys)
        for ((error, failure) in expected) for (use in FingerprintUse.entries) for (text in phoneTexts) assertEquals(failure, error.toFailure(use, text))
    }

    @Test fun `any other failure gives the phone's own text, without its last full stops in the owner's settings`() {
        for (text in phoneTexts) {
            assertEquals(FingerprintFailure.Failed(text), FingerprintError.OTHER.toFailure(FingerprintUse.APPROVAL, text))
        }
        assertEquals(
            listOf("", "Failure", "Failure", "Failure", " . ", "line\nnext", "日本語。").map(FingerprintFailure::Failed),
            phoneTexts.map { FingerprintError.OTHER.toFailure(FingerprintUse.OWNER_SETTING, it) },
        )
    }
}
