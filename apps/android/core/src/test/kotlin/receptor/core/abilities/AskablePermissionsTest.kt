package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AskablePermissionsTest {
    private val camera = "android.permission.CAMERA"

    @Test
    fun `the permission names are the ones Android uses`() {
        assertEquals("android.permission.BODY_SENSORS", AskablePermissions.BODY_SENSORS)
        assertEquals("android.permission.health.READ_HEART_RATE", AskablePermissions.READ_HEART_RATE)
    }

    @Test
    fun `body sensors are asked as they are up to Android 15`() {
        listOf(34, 35).forEach { sdkLevel ->
            assertEquals(listOf(AskablePermissions.BODY_SENSORS), AskablePermissions.list(listOf(AskablePermissions.BODY_SENSORS), sdkLevel), "API $sdkLevel")
        }
    }

    @Test
    fun `from Android 16 the body sensors permission is replaced by the heart rate permission`() {
        listOf(36, 37, 40).forEach { sdkLevel ->
            assertEquals(listOf(AskablePermissions.READ_HEART_RATE), AskablePermissions.list(listOf(AskablePermissions.BODY_SENSORS), sdkLevel), "API $sdkLevel")
        }
    }

    @Test
    fun `no level lists a permission it does not grant at runtime`() {
        (34..40).forEach { sdkLevel ->
            val listed = AskablePermissions.list(listOf(camera, AskablePermissions.BODY_SENSORS), sdkLevel)
            assertEquals(sdkLevel < 36, AskablePermissions.BODY_SENSORS in listed, "API $sdkLevel")
            assertEquals(sdkLevel >= 36, AskablePermissions.READ_HEART_RATE in listed, "API $sdkLevel")
        }
    }

    @Test
    fun `other permissions and their order are unchanged at every level`() {
        val declared = listOf(camera, "android.permission.READ_CONTACTS", "android.permission.ACTIVITY_RECOGNITION")
        listOf(34, 35, 36, 37).forEach { assertEquals(declared, AskablePermissions.list(declared, it), "API $it") }
    }

    @Test
    fun `a permission that appears twice after the replacement is listed once`() {
        assertEquals(
            listOf(AskablePermissions.READ_HEART_RATE),
            AskablePermissions.list(listOf(AskablePermissions.BODY_SENSORS, AskablePermissions.READ_HEART_RATE), 36),
        )
        assertFalse(AskablePermissions.list(emptyList(), 36).isNotEmpty())
    }

    @Test
    fun `the heart rate sensor needs the permission of the Android level`() {
        assertEquals(AskablePermissions.BODY_SENSORS, AskablePermissions.getHeartRateSensorPermission(35))
        assertEquals(AskablePermissions.READ_HEART_RATE, AskablePermissions.getHeartRateSensorPermission(36))
        assertEquals(AskablePermissions.READ_HEART_RATE, AskablePermissions.getHeartRateSensorPermission(37))
    }

    @Test
    fun `any level permission list includes both the body sensor and heart rate permissions`() {
        assertEquals(
            listOf(AskablePermissions.BODY_SENSORS, AskablePermissions.READ_HEART_RATE),
            AskablePermissions.listForAnyLevel(listOf(AskablePermissions.BODY_SENSORS)),
        )
        assertEquals(
            listOf(camera, AskablePermissions.BODY_SENSORS, AskablePermissions.READ_HEART_RATE),
            AskablePermissions.listForAnyLevel(listOf(camera, AskablePermissions.BODY_SENSORS)),
        )
        assertEquals(emptyList(), AskablePermissions.listForAnyLevel(emptyList()))
    }
}
