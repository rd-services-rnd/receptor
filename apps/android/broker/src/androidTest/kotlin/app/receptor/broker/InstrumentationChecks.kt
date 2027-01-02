package app.receptor.broker

import android.app.Instrumentation

object InstrumentationChecks {
    fun verify(instrumentation: Instrumentation) {
        val expected = setOf(
            CameraSessionInstrumentation::class.java.name,
            CommandBoundaryInstrumentation::class.java.name,
            ConnectionRecordsInstrumentation::class.java.name,
            HostedStoreInstrumentation::class.java.name,
            StoredBoundaryInstrumentation::class.java.name,
            HealthDailyInstrumentation::class.java.name,
            ItemChangeInstrumentation::class.java.name,
            DbUpgradeInstrumentation::class.java.name,
            SmokeInstrumentation::class.java.name,
            PictureInstrumentation::class.java.name,
            MainNavigationInstrumentation::class.java.name,
            OpenApprovalInstrumentation::class.java.name,
            ServerStartInstrumentation::class.java.name,
            SetupPagesInstrumentation::class.java.name,
        )
        val actual = instrumentation.context.packageManager
            .queryInstrumentation(instrumentation.targetContext.packageName, 0)
            .filter { it.packageName == instrumentation.context.packageName }
            .map { it.name }.toSet()
        check(actual == expected) { "Not all broker instrumentation runners are registered" }
    }
}
