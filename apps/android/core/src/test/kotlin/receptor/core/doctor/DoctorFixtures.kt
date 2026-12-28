package receptor.core.doctor

import receptor.core.features.Feature
import receptor.core.features.Features

object DoctorFixtures {
    val pixel = DeviceFacts("Google", "google", "Pixel 8", "15", 35, "2026-10-05")
    val unrestricted = AppFacts(isBatteryUnrestricted = true, StandbyBucket.ACTIVE, BackgroundRestriction.NOT_RESTRICTED)

    fun healthy(device: DeviceFacts = pixel) = DoctorFacts(
        features = Features(Feature.entries.toSet()),
        device = device,
        receptor = unrestricted,
        shell = ShellCondition.Reporting(lastReportAgoMs = 30_000),
        accessibility = ServiceFacts(isEnabled = true, isBound = true),
        notificationListener = ServiceFacts(isEnabled = true, isBound = true),
        childProcesses = ChildProcessLimit.OFF,
    )
}
