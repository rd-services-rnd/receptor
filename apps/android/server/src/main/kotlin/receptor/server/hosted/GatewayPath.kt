package receptor.server.hosted

import io.ktor.http.HttpMethod
import receptor.server.http.RoutePaths

internal enum class GatewayPath(val method: HttpMethod, val path: String) {
    MCP(HttpMethod.Post, RoutePaths.MCP),
    AUTHORIZE(HttpMethod.Get, RoutePaths.AUTHORIZE),
    AUTHORIZE_WAIT(HttpMethod.Get, RoutePaths.AUTHORIZE_WAIT),
    TOKEN(HttpMethod.Post, RoutePaths.TOKEN),
    ACTIVITY(HttpMethod.Get, RoutePaths.ACTIVITY),
    HEALTH(HttpMethod.Get, RoutePaths.HEALTH),
    NARROW(HttpMethod.Post, RoutePaths.NARROW),
    ;

    companion object {
        fun find(method: String, path: String): GatewayPath? = entries.firstOrNull { it.method.value == method && it.path == path }
    }
}
