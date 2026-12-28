package receptor.core.modules.texts

import java.net.URI

object TextsColumns {
    val messages = listOf(
        "_id", "thread_id", "address", "person", "date", "date_sent", "protocol", "read", "status", "type",
        "reply_path_present", "subject", "body", "service_center", "locked", "sub_id", "error_code", "creator", "seen",
    )
    val conversations = listOf("thread_id", "msg_count", "snippet")

    private val numeric = setOf(
        "_id", "thread_id", "person", "date", "date_sent", "protocol", "read", "status", "type",
        "reply_path_present", "locked", "sub_id", "error_code", "seen", "msg_count",
    )

    fun toDefaultProjection(uri: String): List<String> =
        if (URI.create(uri).path.trim('/') == "conversations") conversations else messages

    fun isNumeric(column: String): Boolean = column in numeric
}
