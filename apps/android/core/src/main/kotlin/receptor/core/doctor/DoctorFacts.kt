package receptor.core.doctor

import receptor.core.features.Features

data class DoctorFacts(
    val features: Features,
    val device: DeviceFacts,
    val receptor: AppFacts,
    val shell: ShellCondition,
    val accessibility: ServiceFacts,
    val notificationListener: ServiceFacts,
    val childProcesses: ChildProcessLimit,
)

data class DeviceFacts(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val securityPatch: String,
) {
    val vendor: Vendor get() = Vendor.toVendor(manufacturer, brand)
}

data class AppFacts(
    val isBatteryUnrestricted: Boolean,
    val standbyBucket: StandbyBucket,
    val background: BackgroundRestriction,
)

enum class BackgroundRestriction { RESTRICTED, NOT_RESTRICTED, UNKNOWN }

data class ServiceFacts(val isEnabled: Boolean, val isBound: Boolean)

sealed interface ShellReport {
    data object None : ShellReport
    data class Received(val isRunning: Boolean, val lastReportAgoMs: Long) : ShellReport

    companion object {
        const val STALE_AFTER_MS = 3 * 60_000L
    }
}
