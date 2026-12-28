package receptor.server.files

import io.ktor.http.HttpMethod
import receptor.server.http.RoutePaths

internal object FileLinkParameter {
    const val TOKEN = "token"
    const val NAME = "name"
}

internal enum class FileLinkRoute(val method: HttpMethod, val template: String) {
    DOWNLOAD(HttpMethod.Get, "${RoutePaths.DOWNLOAD}/{${FileLinkParameter.TOKEN}}/{${FileLinkParameter.NAME}?}"),
    UPLOAD_PAGE(HttpMethod.Get, "${RoutePaths.UPLOAD}/{${FileLinkParameter.TOKEN}}"),
    UPLOAD_POST(HttpMethod.Post, "${RoutePaths.UPLOAD}/{${FileLinkParameter.TOKEN}}/{${FileLinkParameter.NAME}?}"),
    UPLOAD_PUT(HttpMethod.Put, "${RoutePaths.UPLOAD}/{${FileLinkParameter.TOKEN}}/{${FileLinkParameter.NAME}?}"),
}
