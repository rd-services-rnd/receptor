package receptor.server.http

import receptor.core.files.FileLinkAddress

internal object RoutePaths {
    const val REGISTER = "/register"
    const val MCP = "/mcp"
    const val AUTHORIZE = "/authorize"
    const val AUTHORIZE_WAIT = "/authorize/wait"
    const val TOKEN = "/token"
    const val ACTIVITY = "/activity"
    const val HEALTH = "/health"
    const val NARROW = "/narrow"
    const val DOWNLOAD = FileLinkAddress.DOWNLOAD_PATH
    const val UPLOAD = FileLinkAddress.UPLOAD_PATH
}
