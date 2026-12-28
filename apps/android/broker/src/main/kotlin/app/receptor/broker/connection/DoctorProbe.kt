package app.receptor.broker.connection

import android.app.ActivityManager
import android.os.Build
import app.receptor.broker.BrokerApp
import app.receptor.broker.NotifListener
import app.receptor.broker.commands.Status
import app.receptor.broker.ui.screens.setup.batteryFree
import receptor.core.doctor.AppFacts
import receptor.core.doctor.BackgroundRestriction
import receptor.core.doctor.DeviceFacts
import receptor.core.doctor.DoctorFacts
import receptor.core.doctor.ServiceFacts

object DoctorProbe {
    fun getFacts(app: BrokerApp): DoctorFacts = DoctorFacts(
        features = app.features,
        device = DeviceFacts(Build.MANUFACTURER, Build.BRAND, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT, Build.VERSION.SECURITY_PATCH),
        receptor = AppFacts(batteryFree(app), Status.standbyBucket(app), backgroundRestriction(app)),
        shell = app.shell.status().condition,
        accessibility = ServiceFacts(app.screen.isEnabled(), app.screen.isWatching),
        notificationListener = ServiceFacts(NotifListener.isEnabled(app), NotifListener.instance != null),
        childProcesses = Status.childProcessLimit(app),
    )

    private fun backgroundRestriction(app: BrokerApp) =
        if (app.getSystemService(ActivityManager::class.java).isBackgroundRestricted) BackgroundRestriction.RESTRICTED
        else BackgroundRestriction.NOT_RESTRICTED
}
