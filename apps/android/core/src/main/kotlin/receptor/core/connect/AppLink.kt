package receptor.core.connect

import java.net.URLEncoder

data class AppLink(
    val label: String,
    val page: String,
    val addressParameter: String? = null,
    val note: String? = null,
) {
    fun toUrl(address: String): String =
        if (addressParameter == null) page
        else "$page&$addressParameter=${URLEncoder.encode(address, Charsets.UTF_8)}"
}
