package receptor.core.prefs

import receptor.core.cli.Times
import java.time.ZoneId

object StoredHealthTime {
    fun parse(stored: String?, now: () -> Long, zone: () -> ZoneId, recordInputFailure: (String) -> Unit): Long {
        if (stored == null) return now()
        return runCatching { Times.since(stored, now(), zone(), recordInputFailure = recordInputFailure) }.getOrElse {
            recordInputFailure("Invalid stored health time")
            now()
        }
    }
}
