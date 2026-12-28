package receptor.server.files

import io.ktor.http.decodeURLPart

internal class FileLinkMatch(val route: FileLinkRoute, val token: String, val name: String?)

internal object FileLinkPath {
    private val TOKEN_FORMAT = Regex("^[A-Za-z0-9_-]+$")
    private val PARAMETER = Regex("^\\{([a-z]+)(\\?)?\\}$")

    fun find(method: String, path: String): FileLinkMatch? =
        if (path.startsWith("/")) FileLinkRoute.entries.firstNotNullOfOrNull { match(it, method, path) } else null

    private fun match(route: FileLinkRoute, method: String, path: String): FileLinkMatch? {
        if (route.method.value != method) return null
        val actual = splitSegments(path)
        val pattern = splitSegments(route.template)
        if (actual.size > pattern.size) return null
        val values = mutableMapOf<String, String>()
        for ((index, part) in pattern.withIndex()) {
            val parameter = PARAMETER.matchEntire(part)
            val segment = actual.getOrNull(index)
            when {
                segment == null && parameter?.groupValues?.get(2) == OPTIONAL -> continue
                segment == null -> return null
                parameter == null -> if (segment != part) return null
                else -> {
                    val decoded = decodeSegmentOrNull(segment)
                    val parameterName = parameter.groupValues[1]
                    if (decoded != null) values[parameterName] = decoded else if (parameterName != FileLinkParameter.NAME) return null
                }
            }
        }
        val token = values[FileLinkParameter.TOKEN]?.takeIf(TOKEN_FORMAT::matches) ?: return null
        return FileLinkMatch(route, token, values[FileLinkParameter.NAME]?.takeIf { it.isNotEmpty() })
    }

    private fun splitSegments(path: String): List<String> = path.removePrefix("/").removeSuffix("/").split('/')

    private fun decodeSegmentOrNull(segment: String): String? = runCatching { segment.decodeURLPart() }.getOrNull()

    private const val OPTIONAL = "?"
}
