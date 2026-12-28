package receptor.core.cli

import receptor.core.android.PermissionInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PermissionInputTest {
    @Test fun aRequestWithoutPermissionsFinishesAndAnyOtherKeepsEveryWord() {
        assertEquals(PermissionInput.Finish, PermissionInput.parse(emptyList()))
        for (permissions in listOf(listOf(""), listOf("permission", "permission", " other "))) {
            assertEquals(permissions, assertIs<PermissionInput.Request>(PermissionInput.parse(permissions)).permissions)
        }
    }
}
