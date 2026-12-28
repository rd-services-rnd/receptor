package receptor.core.doctor

enum class Vendor(
    val key: String,
    val label: String,
    val batteryLimit: String,
    val batteryPath: String,
    val autostart: Autostart,
    private val names: Set<String>,
) {
    SAMSUNG(
        "samsung", "Samsung (One UI)", "Sleeping apps and Deep sleeping apps",
        "Settings > Battery > Background usage limits: take both Receptor apps out of Sleeping and Deep sleeping apps, and turn off Put unused apps to sleep",
        Autostart.NotLimited("One UI has no autostart switch; Background usage limits covers it"),
        setOf("samsung"),
    ),
    XIAOMI(
        "xiaomi", "Xiaomi (MIUI or HyperOS)", "Battery saver per app",
        "App info > Battery saver: choose No restrictions for both Receptor apps",
        Autostart.CheckManually("Security app > Permissions > Autostart: turn on both Receptor apps", SettingsScreen.XIAOMI_AUTOSTART),
        setOf("xiaomi", "redmi", "poco"),
    ),
    OPPO(
        "oppo", "Oppo (ColorOS)", "Background freeze and battery optimisation",
        "App info > Battery usage: turn on Allow background activity for both Receptor apps",
        Autostart.CheckManually("App info > Battery usage: turn on Allow auto launch for both Receptor apps", SettingsScreen.APP_DETAILS),
        setOf("oppo"),
    ),
    REALME(
        "realme", "Realme (Realme UI)", "Background freeze and battery optimisation",
        OPPO.batteryPath,
        OPPO.autostart,
        setOf("realme"),
    ),
    ONEPLUS(
        "oneplus", "OnePlus (OxygenOS)", "Advanced optimisation and Sleep standby optimisation",
        "Settings > Battery > Advanced settings: turn off Sleep standby optimisation; App info > Battery usage: Allow background activity for both Receptor apps",
        Autostart.CheckManually("App info > Battery usage: turn on Allow auto launch for both Receptor apps", SettingsScreen.APP_DETAILS),
        setOf("oneplus"),
    ),
    VIVO(
        "vivo", "Vivo (Funtouch OS or OriginOS)", "Background power consumption management",
        "Settings > Battery > Background power consumption management: allow both Receptor apps",
        Autostart.CheckManually("i Manager > App manager > Autostart manager: turn on both Receptor apps", SettingsScreen.VIVO_AUTOSTART),
        setOf("vivo", "iqoo"),
    ),
    HUAWEI(
        "huawei", "Huawei (EMUI)", "App launch",
        "Settings > Battery > App launch: turn off Manage automatically for both Receptor apps",
        Autostart.CheckManually("Settings > Battery > App launch: allow Auto-launch, Secondary launch and Run in background for both Receptor apps", SettingsScreen.HUAWEI_APP_LAUNCH),
        setOf("huawei"),
    ),
    HONOR(
        "honor", "Honor (MagicOS)", "App launch",
        HUAWEI.batteryPath,
        HUAWEI.autostart,
        setOf("honor"),
    ),
    GOOGLE(
        "google", "Google (Pixel)", "Adaptive Battery",
        "App info > App battery usage: choose Unrestricted for both Receptor apps",
        Autostart.NotLimited("Pixel phones have no autostart switch"),
        setOf("google"),
    ),
    OTHER(
        "other", "Other", "Battery optimisation",
        "App info > Battery: choose Unrestricted for both Receptor apps",
        Autostart.CheckManually("Look in App info and the battery settings for an autostart or auto launch switch, and turn it on for both Receptor apps", SettingsScreen.APP_DETAILS),
        emptySet(),
    ),
    ;

    sealed interface Autostart {
        data class NotLimited(val detail: String) : Autostart
        data class CheckManually(val path: String, val screen: SettingsScreen) : Autostart
    }

    companion object {
        fun toVendor(manufacturer: String, brand: String): Vendor {
            val names = listOf(manufacturer, brand).map { it.trim().lowercase() }
            return names.firstNotNullOfOrNull { name -> entries.firstOrNull { name in it.names } } ?: OTHER
        }
    }
}
