package receptor.core.doctor

object DeveloperOptions {
    const val ACTION_APPLICATION_DEVELOPMENT_SETTINGS = "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"
    const val ACTION_DEVICE_INFO_SETTINGS = "android.settings.DEVICE_INFO_SETTINGS"

    fun isEnabled(settingValue: Int): Boolean = settingValue == 1

    fun toIntentActions(isEnabled: Boolean): List<String> =
        if (isEnabled) listOf(ACTION_APPLICATION_DEVELOPMENT_SETTINGS, ACTION_DEVICE_INFO_SETTINGS)
        else listOf(ACTION_DEVICE_INFO_SETTINGS)
}
