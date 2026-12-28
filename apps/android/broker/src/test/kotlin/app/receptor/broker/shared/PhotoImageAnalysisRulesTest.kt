package app.receptor.broker.shared

import android.graphics.ImageDecoder.DecodeException
import com.google.mlkit.common.MlKitException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class PhotoImageAnalysisRulesTest {
    @Test fun sourceExceptionsCanBeRetriedButIncompleteAndMalformedImagesCannot() {
        assertEquals(PhotoDecodeResult.TemporaryFailure, PhotoImageLoader.classifyDecodeError(DecodeException.SOURCE_EXCEPTION))
        assertEquals(PhotoDecodeResult.PermanentFailure, PhotoImageLoader.classifyDecodeError(DecodeException.SOURCE_INCOMPLETE))
        assertEquals(PhotoDecodeResult.PermanentFailure, PhotoImageLoader.classifyDecodeError(DecodeException.SOURCE_MALFORMED_DATA))
    }

    @Test fun paddingOnlyExtendsSidesBelowTheMinimum() {
        assertEquals(32 to 32, PhotoImageLoader.paddedSize(10, 10))
        assertEquals(512 to 32, PhotoImageLoader.paddedSize(512, 12))
        assertEquals(32 to 512, PhotoImageLoader.paddedSize(12, 512))
        assertEquals(32 to 32, PhotoImageLoader.paddedSize(32, 32))
        assertEquals(400 to 300, PhotoImageLoader.paddedSize(400, 300))
    }

    @Test fun onlyInvalidInputPermanentlyFailsAnalysis() {
        assertTrue(isPermanentMlKitError(MlKitException.INVALID_ARGUMENT))
        assertFalse(isPermanentMlKitError(MlKitException.UNAVAILABLE))
        assertFalse(isPermanentMlKitError(MlKitException.INTERNAL))
    }

    @Test fun aModelDownloadThatKeepsFailingIsTriedAgainAtGrowingGaps() {
        assertEquals(listOf(5L, 15L, 60L, 360L, 360L), (1..5).map { getModelRetryDelayMs(it) / 60_000 })
    }
}
