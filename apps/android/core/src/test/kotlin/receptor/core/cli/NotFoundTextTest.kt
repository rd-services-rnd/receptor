package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotFoundTextTest {
    @Test fun aMissingPathIsNamedInTheMessage() {
        assertEquals("No file or folder at /storage/emulated/0/DCIM/gone.jpg.", NotFoundText.buildMissingPath("/storage/emulated/0/DCIM/gone.jpg"))
    }

    @Test fun theOwnerIsToldWhichPathWasMissing() {
        assertEquals("No file or folder at /data/gone.txt", NotFoundText.findOwnerSentence(NotFoundText.buildMissingPath("/data/gone.txt")))
    }

    @Test fun theOwnerStillHearsWhatTheScreenLackedAndWhichFieldWasMissing() {
        assertEquals("Nothing in Maps says \"Go\"", NotFoundText.findOwnerSentence("Nothing in Maps says \"Go\"."))
        assertEquals("No field in Notes is labelled \"Title\"", NotFoundText.findOwnerSentence("No field in Notes is labelled \"Title\"."))
    }

    @Test fun otherNotFoundMessagesAreNotShownToTheOwner() {
        assertNull(NotFoundText.findOwnerSentence("Nothing on screen scrolls."))
        assertNull(NotFoundText.findOwnerSentence("Reached the end without finding \"Done\"."))
        assertNull(NotFoundText.findOwnerSentence("Only 1 things in Maps match: text \"Go\"."))
        assertNull(NotFoundText.findOwnerSentence(null))
    }
}
