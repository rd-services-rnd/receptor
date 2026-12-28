package receptor.core.apps

import kotlin.test.Test
import kotlin.test.assertEquals

class SystemPackagesTest {
    @Test
    fun `the never-touch list names settings, permission screens, installers, the Play Store, Play services and the system UI`() {
        assertEquals(
            setOf(
                "com.android.settings", "com.google.android.permissioncontroller", "com.android.permissioncontroller",
                "com.google.android.packageinstaller", "com.android.packageinstaller", "com.android.vending",
                "com.google.android.gms", "com.android.systemui",
            ),
            SystemPackages.NEVER_TOUCH,
        )
    }

    @Test
    fun `system screens are settings, the Health Connect controllers and the permission screens`() {
        assertEquals(
            setOf(
                "com.android.settings", "com.google.android.healthconnect.controller", "com.android.healthconnect.controller",
                "com.google.android.permissioncontroller", "com.android.permissioncontroller",
            ),
            SystemPackages.SYSTEM_SCREENS,
        )
    }

    @Test
    fun `Health Connect is the health data app and both controllers`() {
        assertEquals(
            setOf("com.google.android.apps.healthdata", "com.google.android.healthconnect.controller", "com.android.healthconnect.controller"),
            SystemPackages.HEALTH_CONNECT,
        )
    }

    @Test
    fun `permission screens are both permission controllers`() {
        assertEquals(setOf("com.google.android.permissioncontroller", "com.android.permissioncontroller"), SystemPackages.PERMISSION_CONTROLLERS)
    }

    @Test
    fun `system surfaces are android, the system UI and the intent resolver`() {
        assertEquals(setOf("android", "com.android.systemui", "com.android.intentresolver"), SystemPackages.SYSTEM_SURFACES)
    }
}
