package app.receptor.broker

import android.app.Notification
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Process
import android.service.notification.StatusBarNotification
import app.receptor.broker.apps.AppLaunch
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.apps.AppLabels
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Description
import receptor.core.cli.Io
import receptor.core.files.PathKindResult

object AppLabelChecks {
    fun verify(app: BrokerApp) {
        val command = AppLaunch(app)
        fun description(pkg: String): Description? {
            val call = Call(command, Args.parse(listOf(pkg), command.allOptions()), Caller("label-check", "Test", ""), UnusedIo, recordInputFailure = {})
            return command.describe(call)
        }
        check(description(app.packageName) == Description("Open Receptor", done = "Opened Receptor", app = "Receptor"))
        for (pkg in receptor.core.apps.SystemPackages.HEALTH_CONNECT) {
            check(description(pkg) == Description("Open Health Connect", done = "Opened Health Connect", app = "Health Connect"))
        }
        val missing = "app.receptor.boundary.missing"
        check(app.labels.readOrUsePackageName(missing, AppLabels.Fallback.ANY_FAILURE) == missing)
        check(description(missing) == Description("Open an app", done = "Opened an app"))
        fun notification(pkg: String) = StatusBarNotification(pkg, pkg, 1, null, Process.myUid(), 0, 0,
            Notification().apply { extras = Bundle() }, Process.myUserHandle(), 0L)
        check(NotifListener.describe(app, notification(app.packageName), false)["app"]?.jsonPrimitive?.content == "Receptor")
        val row = NotifListener.describe(app, notification(missing), false)
        check(row["app"]?.jsonPrimitive?.content == missing)
        check(row["package"]?.jsonPrimitive?.content == missing)
        val denied = object : ContextWrapper(app) {
            override fun getPackageManager(): PackageManager = throw SecurityException("Denied for check")
        }
        var propagated = false
        try {
            NotifListener.describe(denied, notification(missing), false)
        } catch (_: SecurityException) {
            propagated = true
        }
        check(propagated)
    }

    private object UnusedIo : Io {
        override val clock = receptor.core.Clock { 0 }
        override val cwd: String? = null
        override val home: String? = null
        override suspend fun out(text: String): Unit = error("Unexpected output")
        override suspend fun err(text: String): Unit = error("Unexpected error")
        override suspend fun stdin(): ByteArray = error("Unexpected stdin")
        override suspend fun copyStdin(to: java.io.OutputStream, limit: receptor.core.cli.StdinLimit): Long = error("Unexpected stdin")
        override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected file")
        override suspend fun readPathKind(path: String): PathKindResult = error("Unexpected path check")
    }
}
