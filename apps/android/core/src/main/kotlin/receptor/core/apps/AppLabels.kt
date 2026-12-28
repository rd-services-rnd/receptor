package receptor.core.apps

import receptor.core.FailureRecorder

class AppLabels<Info>(
    private val getInfo: (String) -> Info,
    private val readLabel: (Info) -> String,
    private val isMissingPackage: (Throwable) -> Boolean,
    private val healthConnectPackages: Set<String>,
    private val recordFailure: FailureRecorder,
    private val recordMissingPackage: FailureRecorder = recordFailure,
) {
    enum class Fallback(val usesHealthConnectName: Boolean, val handlesMissingOnly: Boolean) {
        ANY_FAILURE(false, false),
        MISSING_PACKAGE(false, true),
        HEALTH_CONNECT(true, false),
    }

    fun readOrUsePackageName(pkg: String, fallback: Fallback): String {
        if (fallback.usesHealthConnectName && pkg in healthConnectPackages) return "Health Connect"
        return readOrRecordFailure(fallback) { getInfo(pkg) }.getOrDefault(pkg)
    }

    fun findApplicationLabelOrRecordFailure(info: Info): String? =
        readOrRecordFailure(Fallback.ANY_FAILURE) { info }.getOrNull()

    companion object {
        fun <Entry> listLauncherLabels(
            entries: List<Entry>,
            packageName: (Entry) -> String,
            readLabel: (Entry) -> String,
            isHidden: (String) -> Boolean,
        ): List<Pair<String, String>> = entries
            .map { packageName(it) to readLabel(it) }
            .distinctBy { it.first }
            .filterNot { isHidden(it.first) }
            .sortedBy { it.second.lowercase() }
    }

    private inline fun readOrRecordFailure(fallback: Fallback, info: () -> Info): Result<String> = try {
        Result.success(readLabel(info()))
    } catch (failure: Throwable) {
        val isMissing = isMissingPackage(failure)
        if (fallback.handlesMissingOnly && !isMissing) throw failure
        val record = if (isMissing) recordMissingPackage else recordFailure
        record("Application label lookup failed")
        Result.failure(failure)
    }
}
