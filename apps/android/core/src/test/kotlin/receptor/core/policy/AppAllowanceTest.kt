package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class AppAllowanceTest {
    @Test
    fun `the allow picker leaves out hidden apps, allowed apps and every app agents can never touch`() {
        assertEquals(
            setOf(
                "com.example.hidden", "com.example.allowed",
                "com.android.settings", "com.google.android.permissioncontroller", "com.android.permissioncontroller",
                "com.google.android.packageinstaller", "com.android.packageinstaller", "com.android.vending",
                "com.google.android.gms", "com.android.systemui",
            ),
            AppAllowance.buildAllowPickerExclusions(setOf("com.example.hidden"), listOf("com.example.allowed")),
        )
    }
}
