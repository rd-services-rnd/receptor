package receptor.core.connect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignInWaitTest {
    private data class Request(val id: String, val isSignIn: Boolean)

    @Test fun findsTheFirstPendingSignInRequest() {
        val other = Request("out-1", isSignIn = false)
        val firstSignIn = Request("sign-1", isSignIn = true)
        val secondSignIn = Request("sign-2", isSignIn = true)

        assertNull(SignInWait.findPending(emptyList<Request>()) { it.isSignIn })
        assertNull(SignInWait.findPending(listOf(other)) { it.isSignIn })
        assertEquals(firstSignIn, SignInWait.findPending(listOf(other, firstSignIn, secondSignIn)) { it.isSignIn })
    }

    @Test fun autoOpensOnceWhenVisibleResumedAndUnlocked() {
        assertTrue(
            SignInWait.shouldAutoOpen(
                requestId = "sign-1",
                isPreviewBeneath = false,
                isResumed = true,
                isKeyguardLocked = false,
                openedIds = emptySet(),
            ),
        )
    }

    @Test fun doesNotAutoOpenOverLockScreenWhenPausedOrWhilePreviewingBeneath() {
        assertFalse(SignInWait.shouldAutoOpen(null, isPreviewBeneath = false, isResumed = true, isKeyguardLocked = false, openedIds = emptySet()))
        assertFalse(SignInWait.shouldAutoOpen("sign-1", isPreviewBeneath = true, isResumed = true, isKeyguardLocked = false, openedIds = emptySet()))
        assertFalse(SignInWait.shouldAutoOpen("sign-1", isPreviewBeneath = false, isResumed = false, isKeyguardLocked = false, openedIds = emptySet()))
        assertFalse(SignInWait.shouldAutoOpen("sign-1", isPreviewBeneath = false, isResumed = true, isKeyguardLocked = true, openedIds = emptySet()))
    }

    @Test fun doesNotReopenARequestAfterBackingOutButAutoOpensANewerOne() {
        val opened = setOf("sign-1")
        assertFalse(SignInWait.shouldAutoOpen("sign-1", isPreviewBeneath = false, isResumed = true, isKeyguardLocked = false, openedIds = opened))
        assertTrue(SignInWait.shouldAutoOpen("sign-2", isPreviewBeneath = false, isResumed = true, isKeyguardLocked = false, openedIds = opened))
    }
}
