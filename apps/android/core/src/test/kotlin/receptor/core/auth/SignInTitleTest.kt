package receptor.core.auth

import kotlin.test.Test
import kotlin.test.assertEquals

class SignInTitleTest {
    @Test fun everySignInIsAskedAsANewConnection() {
        assertEquals("Connect Claude to this phone?", SignInTitle.build("Claude"))
    }
}
