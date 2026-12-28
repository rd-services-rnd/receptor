package receptor.server.direct

import kotlinx.coroutines.withTimeoutOrNull

private const val DISCARD_LIMIT_MS = 5_000L
private const val QUIET_MS = 1_000L

internal suspend fun discardUntilQuiet(readMore: suspend () -> Boolean) {
    withTimeoutOrNull(DISCARD_LIMIT_MS) {
        while (withTimeoutOrNull(QUIET_MS) { readMore() } == true) Unit
    }
}
