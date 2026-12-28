package receptor.core.doctor

import receptor.core.features.Feature

enum class Check(val key: String, val feature: Feature? = null) {
    ANDROID("android"),
    RECEPTOR_BATTERY("receptor.battery"),
    RECEPTOR_BACKGROUND("receptor.background"),
    RECEPTOR_STANDBY_BUCKET("receptor.standby_bucket"),
    SHELL_RUNNING("shell.running"),
    ACCESSIBILITY("accessibility", Feature.SCREEN_CONTROL),
    NOTIFICATION_LISTENER("notification_listener"),
    AUTOSTART("autostart"),
    CHILD_PROCESSES("child_processes"),
}
