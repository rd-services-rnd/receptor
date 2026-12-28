package receptor.core.modules.texts

import kotlinx.serialization.Serializable
import receptor.core.modules.hasAtMostCodePoints
import java.net.URI

sealed interface TextsRequest {
    @Serializable
    class Send(val to: String, val body: String) : TextsRequest {
        init {
            require(to.isNotEmpty() && to.hasAtMostCodePoints(TextsLimits.ADDRESS_MAX_CODE_POINTS))
            require(body.isNotEmpty() && body.hasAtMostCodePoints(TextsLimits.BODY_MAX_CODE_POINTS))
        }
    }

    @Serializable
    class Query(
        val uri: String,
        val projection: List<String>,
        val selection: String?,
        val selectionArgs: List<String>,
        val limit: Int,
        val sortOrder: String? = null,
    ) : TextsRequest {
        init {
            val address = URI.create(uri)
            require(address.scheme == "content" && address.rawAuthority == "sms")
            require(address.rawQuery == null && address.rawFragment == null)
            require(projection.size in 1..TextsLimits.QUERY_MAX_COLUMNS && projection.toSet().size == projection.size)
            require(projection.all(columnName::matches))
            require(selection?.isNotBlank() ?: selectionArgs.isEmpty())
            require(limit in 1..TextsLimits.QUERY_MAX_ROWS)
            require(sortOrder == null || TextsSortOrder.isValid(sortOrder))
            require(Charsets.UTF_8.newEncoder().canEncode(selection.orEmpty()))
            require(selectionArgs.all { Charsets.UTF_8.newEncoder().canEncode(it) })
        }

        companion object {
            private val columnName = Regex("[a-zA-Z_][a-zA-Z_0-9]*")
        }
    }

    @Serializable
    data object Empty : TextsRequest
}
