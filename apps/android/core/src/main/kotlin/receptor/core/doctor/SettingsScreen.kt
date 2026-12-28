package receptor.core.doctor

enum class SettingsScreen(val kind: Kind, val target: String) {
    APP_DETAILS(Kind.ACTION, "android.settings.APPLICATION_DETAILS_SETTINGS"),
    BATTERY_OPTIMISATION(Kind.ACTION, "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"),
    ACCESSIBILITY(Kind.ACTION, "android.settings.ACCESSIBILITY_SETTINGS"),
    NOTIFICATION_LISTENER(Kind.ACTION, "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"),
    DEVELOPER_OPTIONS(Kind.ACTION, DeveloperOptions.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    XIAOMI_AUTOSTART(Kind.COMPONENT, "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity"),
    VIVO_AUTOSTART(Kind.COMPONENT, "com.vivo.permissionmanager/com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
    HUAWEI_APP_LAUNCH(Kind.COMPONENT, "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
    ;

    enum class Kind(val jsonKey: String, val label: String) {
        ACTION("settings_action", "Settings action"),
        COMPONENT("settings_component", "Settings screen"),
    }
}
