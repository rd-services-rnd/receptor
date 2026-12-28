package receptor.core.approval

import kotlin.test.Test
import kotlin.test.assertEquals

class FingerprintErrorTest {
    @Test fun `tapping cancel on an owner setting prompt is dismissed instead of an error`() {
        assertEquals(FingerprintFailure.Dismissed, FingerprintError.NEGATIVE_BUTTON.toFailure(FingerprintUse.OWNER_SETTING, "Cancel"))
    }

    @Test fun `tapping cancel on an approval prompt is dismissed`() {
        assertEquals(FingerprintFailure.Dismissed, FingerprintError.NEGATIVE_BUTTON.toFailure(FingerprintUse.APPROVAL, "Cancel"))
    }
}
