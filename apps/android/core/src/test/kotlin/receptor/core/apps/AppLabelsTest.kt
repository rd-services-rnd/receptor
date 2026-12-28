package receptor.core.apps

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppLabelsTest {
    private class MissingPackage : Exception("missing")
    private val healthPackages = setOf("health.provider", "health.module")
    private val packages = listOf("", "missing", "installed", "health.provider", "health.module", "名字", "a.b.c")
    private val labels = listOf("", "App", " App ", "名字", "Line\nlabel", "a.b.c")
    private val failures = listOf(null, MissingPackage(), SecurityException("denied"), IllegalStateException("state"), AssertionError("error"))

    @Test fun keepsAllLabelFallbacksAndHealthConnectNames() {
        for (door in listOf("gate", "risk", "ui", "notification", "activity", "status")) {
            for (pkg in packages) for (label in labels) for (failure in failures) {
                val read = { if (failure != null) throw failure else label }
                val expected = snapshot { toExpectedLabel(door, pkg, read) }
                val fallback = when (door) {
                    "gate" -> AppLabels.Fallback.HEALTH_CONNECT
                    "ui", "notification" -> AppLabels.Fallback.MISSING_PACKAGE
                    else -> AppLabels.Fallback.ANY_FAILURE
                }
                val events = mutableListOf<String>()
                var reads = 0
                val shared = AppLabels({ it }, { reads++; read() }, { it is MissingPackage }, healthPackages, events::add)
                assertEquals(expected, snapshot { shared.readOrUsePackageName(pkg, fallback) })
                val bypassed = door == "gate" && pkg in healthPackages
                assertEquals(if (bypassed) 0 else 1, reads)
                val handled = !bypassed && failure != null && (door !in listOf("ui", "notification") || failure is MissingPackage)
                assertEquals(if (handled) listOf("Application label lookup failed") else emptyList(), events)
            }
        }
    }

    private fun toExpectedLabel(door: String, pkg: String, read: () -> String): String = when (door) {
        "gate" -> if (pkg in healthPackages) "Health Connect" else runCatching(read).getOrDefault(pkg)
        "risk" -> runCatching(read).getOrDefault(pkg)
        "ui" -> try { read() } catch (_: MissingPackage) { pkg }
        "notification" -> try { read() } catch (_: MissingPackage) { pkg }
        "activity" -> runCatching(read).getOrDefault(pkg)
        "status" -> runCatching(read).getOrDefault(pkg)
        else -> error(door)
    }

    private fun snapshot(block: () -> String): String = try {
        "label:${block()}"
    } catch (failure: Throwable) {
        "failure:${failure.javaClass.simpleName}:${failure.message}"
    }

    @Test fun knownApplicationInfoKeepsTheNullableFinanceLabelAndIsNotReadAgain() {
        val info = Any()
        val readInfos = mutableListOf<Any>()
        val events = mutableListOf<String>()
        var failed = false
        val reader = AppLabels<Any>(
            { error("Known info must not be fetched again") },
            { readInfos += it; if (failed) error("private test content") else "Local bank" },
            { false }, emptySet(), events::add,
        )
        assertEquals("Local bank", reader.findApplicationLabelOrRecordFailure(info))
        failed = true
        assertEquals(null, reader.findApplicationLabelOrRecordFailure(info))
        assertEquals(listOf(info, info), readInfos)
        assertEquals(listOf("Application label lookup failed"), events)
    }

    @Test fun missingPackageFallbackUsesThePackageNameOnlyWhenThePackageIsMissing() {
        val events = mutableListOf<String>()
        fun reader(failure: Throwable) = AppLabels<String>({ throw failure }, { it }, { it is MissingPackage }, emptySet(), events::add)
        assertEquals("gone.app", reader(MissingPackage()).readOrUsePackageName("gone.app", AppLabels.Fallback.MISSING_PACKAGE))
        assertFailsWith<SecurityException> { reader(SecurityException("denied")).readOrUsePackageName("some.app", AppLabels.Fallback.MISSING_PACKAGE) }
        assertFailsWith<IllegalStateException> { reader(IllegalStateException("dead")).readOrUsePackageName("some.app", AppLabels.Fallback.MISSING_PACKAGE) }
        assertEquals(listOf("Application label lookup failed"), events)
    }

    @Test fun missingPackagesUseTheExpectedStateRecorder() {
        val warnings = mutableListOf<String>()
        val expected = mutableListOf<String>()
        val reader = AppLabels<String>({ throw MissingPackage() }, { it }, { it is MissingPackage }, emptySet(), warnings::add, expected::add)
        assertEquals("missing", reader.readOrUsePackageName("missing", AppLabels.Fallback.ANY_FAILURE))
        assertEquals(emptyList(), warnings)
        assertEquals(listOf("Application label lookup failed"), expected)
    }
}
