package app.receptor.broker.phone

import android.content.pm.PackageManager
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.FailureRecorder
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Opt
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.Tier
import receptor.core.cli.UpdateInput
import receptor.core.update.InstallSource
import receptor.core.update.ManualUpdate

data class BuildInfo(val version: String, val code: Long, val commit: String, val branch: String, val built: String) {
    val label get() = "$version ($code)"

    companion object {
        private const val SHORT_COMMIT_LENGTH = 7

        fun findInstalled(context: android.content.Context, pkg: String): BuildInfo? = findInstalled(
            readPackage = {
                val info = context.packageManager.getPackageInfo(pkg, PackageManager.GET_META_DATA)
                val md = info.applicationInfo?.metaData
                BuildInfo(
                    info.versionName ?: "?",
                    info.longVersionCode,
                    md?.getString("receptor.commit")?.take(SHORT_COMMIT_LENGTH) ?: "local",
                    md?.getString("receptor.branch") ?: "local",
                    md?.getString("receptor.built") ?: "",
                )
            },
            isNotFound = { it is PackageManager.NameNotFoundException },
            recordFailure = BrokerLog::recordFailure,
            recordExpectedFailure = BrokerLog::recordEvent,
            isExpectedFailure = BrokerLog::isExpectedFailure,
        )

        internal fun findInstalled(
            readPackage: () -> BuildInfo,
            isNotFound: (Throwable) -> Boolean,
            recordFailure: FailureRecorder,
            recordExpectedFailure: FailureRecorder = recordFailure,
            isExpectedFailure: (Throwable) -> Boolean = { false },
        ): BuildInfo? = readInstalledOrRecordFailure(
            failureMessage = "Installed build metadata lookup failed",
            isNotFound = isNotFound,
            recordFailure = recordFailure,
            recordExpectedFailure = recordExpectedFailure,
            isExpectedFailure = isExpectedFailure,
            read = readPackage,
        )
    }
}

internal fun <T> readInstalledOrRecordFailure(
    failureMessage: String,
    isNotFound: (Throwable) -> Boolean,
    recordFailure: FailureRecorder,
    recordExpectedFailure: FailureRecorder = recordFailure,
    isExpectedFailure: (Throwable) -> Boolean = { false },
    read: () -> T,
): T? = try {
    read()
} catch (failure: Exception) {
    if (!isNotFound(failure)) {
        if (isExpectedFailure(failure)) recordExpectedFailure(failureMessage) else recordFailure(failureMessage)
    }
    null
}

class UpdateStatus(
    private val findInstalled: (String) -> BuildInfo?,
    private val getReceptorPackage: () -> String,
) : Command() {
    constructor(app: BrokerApp) : this({ BuildInfo.findInstalled(app, it) }, { app.packageName })

    override val name = "update status"
    override val summary = "Installed versions"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        val r = findInstalled(getReceptorPackage())
        val s = findInstalled(BrokerApp.FRONT_SHELL_PACKAGE)
        call.emit(buildJsonObject {
            put("receptor", r?.label ?: "?")
            put("shell", s?.label ?: "not installed")
            put("commit", r?.commit ?: "?")
            put("branch", r?.branch ?: "?")
        })
        return Exit.OK
    }
}

class UpdateCheck(private val readInstallSource: () -> InstallSource) : Command() {
    override val name = "update check"
    override val summary = "How Receptor is updated"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        call.out(readInstallSource().checkLine)
        return Exit.OK
    }
}

class UpdateInstall(private val readInstallSource: () -> InstallSource) : Command() {
    override val arguments = ArgumentParser(UpdateInput::parse)
    override val name = "update install"
    override val usage = "--file PATH"
    override val summary = "Not supported: the owner installs Receptor updates by hand"
    override val tier = Tier.OUTBOUND
    override val options = listOf(
        Opt("file", "PATH", "the APK (receptor-<version>.apk or receptor-connection-<version>.apk)"),
        Opt("from-stdin", null, "set by the receptor command, which sends the file itself; don't pass it"),
    )
    override val details: String get() = readInstallSource().checkLine

    override suspend fun check(call: Call) {
        call.arguments(arguments).getOrThrow()
        throw Reasons.fail(Reason.NEVER, ManualUpdate.INSTALL_REFUSED, readInstallSource().hint)
    }

    override suspend fun run(call: Call): Int =
        throw Reasons.fail(Reason.NEVER, ManualUpdate.INSTALL_REFUSED, readInstallSource().hint)
}
