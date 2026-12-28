package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class PermissionTimerConventionTest {
    @Test fun noCodeForAPermissionTimerIsLeft() {
        val files = listOf("core", "broker").flatMap(tree::kotlinFiles).filter { "/src/main/" in it.path }
        requireFound("core and broker main Kotlin files", files.size, 200)
        val found = files.flatMap { file -> GONE_CODE.filter { isNamedIn(it, file.text) }.map { "${file.path}: $it" } }
        assertEquals(emptyList(), found)
    }

    @Test fun noOwnerFacingTextPromisesAPermissionTimer() {
        val text = tree.read(tree.getModuleFolder(ModuleFolder.BROKER.moduleName).resolve(STRINGS)).text
        requireFound("characters of owner-facing strings", text.length, 10_000)
        assertEquals(emptyList(), GONE_PHRASES.filter { text.contains(it, ignoreCase = true) })
    }

    @Test fun aQualifiedNameMatchesOnlyWholeAndWithItsOwner() {
        assertEquals(true, isNamedIn("AppAllowance.LAPSE_MS", "val x = AppAllowance.LAPSE_MS"))
        assertEquals(false, isNamedIn("AppAllowance.LAPSE_MS", "private const val LAPSE_MS = 30L"))
        assertEquals(false, isNamedIn("AppAllowance.LAPSE_MS", "val y = AppAllowance.LAPSE_MS_OLD"))
    }

    @Test fun aBareNameMatchesADeclarationAndACallOnAnything() {
        assertEquals(true, isNamedIn("isLive", "fun isLive(now: Long) = true"))
        assertEquals(true, isNamedIn("isLive", "rule != null && rule.isLive() -> admit()"))
        assertEquals(false, isNamedIn("isLive", "val isLiveStream = true"))
        assertEquals(true, isNamedIn("pin = keep", "Risks.turnOnAfterOwnerFingerprint(app, s, pin = keep)"))
    }

    private companion object {
        const val STRINGS = "src/main/res/values/strings.xml"

        val GONE_CODE = listOf(
            "RiskLifetime", "toExpiryMillis", "AppAllowance.LAPSE_MS", "AppAllowance.isLive", "isLive", "Risks.endsAt", "fun endsAt",
            "mapShownUntilMs", "Risks.KEPT", "StoredRiskTime", "isKeptOn",
            "pin = keep", "pin: Boolean", "keep = true", "keep = false", "keep: Boolean",
            "AUTO_PAUSE_MS", "REMIND_BEFORE_MS", "remainingMs", "pausesAtMs", "OPEN_KEEP_ON",
            "checkInRule", "weekSummary", "checkInDue", "pausedItself", "clearReminder", "isReminded", "saveReminded",
            "check_in_due",
        )

        val GONE_PHRASES = listOf(
            "for 24 hours", "90 days", "kept on", "Shown until", "Shown, kept", "Kept allowed", "Allowed, kept",
            "Keep it shown", "Keep it on", "Keep %1\$s allowed", "check-in",
        )

        fun isNamedIn(code: String, text: String): Boolean {
            val before = if ('.' in code) "(?<![\\w.])" else "(?<!\\w)"
            return Regex("$before${Regex.escape(code)}\\b").containsMatchIn(text)
        }
    }
}
