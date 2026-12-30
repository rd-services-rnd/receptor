package receptor.core.connect

import java.net.URLEncoder

data class AppLink(
    val label: String,
    val page: String,
    val parameter: String? = null,
    val note: String? = null,
) {
    fun toUrl(value: String): String =
        if (parameter == null) page
        else "$page${if ('?' in page) '&' else '?'}$parameter=${URLEncoder.encode(value, Charsets.UTF_8)}"
}
