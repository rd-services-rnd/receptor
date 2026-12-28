package receptor.server.http

import io.ktor.util.AttributeKey
import receptor.core.history.History
import receptor.core.history.HistoryEvent.Route
import receptor.core.history.RequestTrace

internal val HISTORY_TRACE = AttributeKey<RequestTrace>("history")

internal fun requestTrace(history: History, id: String?, path: String): RequestTrace? {
    val route = when (path) {
        RoutePaths.MCP -> Route.MCP
        RoutePaths.TOKEN -> Route.TOKEN
        RoutePaths.AUTHORIZE, RoutePaths.AUTHORIZE_WAIT, RoutePaths.REGISTER -> Route.SIGN_IN
        RoutePaths.ACTIVITY -> Route.ACTIVITY
        RoutePaths.HEALTH -> Route.HEALTH
        RoutePaths.NARROW -> Route.CONTROLS
        else -> if (path.startsWith(RoutePaths.DOWNLOAD) || path.startsWith(RoutePaths.UPLOAD)) Route.FILE else return null
    }
    return RequestTrace(history, id, route)
}
