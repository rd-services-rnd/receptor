package receptor.core.abilities

object AskablePermissions {
    const val BODY_SENSORS = "android.permission.BODY_SENSORS"
    const val ACCESS_BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"
    const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    const val READ_HEART_RATE = "android.permission.health.READ_HEART_RATE"
    private const val BODY_SENSORS_REPLACED_AT_SDK_LEVEL = 36

    fun list(declared: List<String>, sdkLevel: Int): List<String> = declared.map { toAskable(it, sdkLevel) }.distinct()

    fun listForAnyLevel(declared: List<String>): List<String> =
        (declared + declared.map { toAskable(it, BODY_SENSORS_REPLACED_AT_SDK_LEVEL) }).distinct()

    fun isHeartRateSensorPermission(permission: String): Boolean = permission in listForAnyLevel(listOf(BODY_SENSORS))

    fun getHeartRateSensorPermission(sdkLevel: Int): String = toAskable(BODY_SENSORS, sdkLevel)

    private fun toAskable(permission: String, sdkLevel: Int): String =
        if (permission == BODY_SENSORS && sdkLevel >= BODY_SENSORS_REPLACED_AT_SDK_LEVEL) READ_HEART_RATE else permission
}
