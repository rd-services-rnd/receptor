package receptor.core.apps

object SystemPackages {
    const val ANDROID = "android"
    const val SETTINGS = "com.android.settings"
    const val SYSTEM_UI = "com.android.systemui"
    const val INTENT_RESOLVER = "com.android.intentresolver"
    const val PLAY_STORE = "com.android.vending"
    const val PLAY_SERVICES = "com.google.android.gms"

    val PERMISSION_CONTROLLERS = setOf("com.google.android.permissioncontroller", "com.android.permissioncontroller")
    val PACKAGE_INSTALLERS = setOf("com.google.android.packageinstaller", "com.android.packageinstaller")
    val HEALTH_CONNECT_CONTROLLERS = setOf("com.google.android.healthconnect.controller", "com.android.healthconnect.controller")
    val HEALTH_CONNECT = setOf("com.google.android.apps.healthdata") + HEALTH_CONNECT_CONTROLLERS

    val NEVER_TOUCH = setOf(SETTINGS) + PERMISSION_CONTROLLERS + PACKAGE_INSTALLERS + setOf(PLAY_STORE, PLAY_SERVICES, SYSTEM_UI)
    val SYSTEM_SCREENS = setOf(SETTINGS) + HEALTH_CONNECT_CONTROLLERS + PERMISSION_CONTROLLERS
    val SYSTEM_SURFACES = setOf(ANDROID, SYSTEM_UI, INTENT_RESOLVER)
}
