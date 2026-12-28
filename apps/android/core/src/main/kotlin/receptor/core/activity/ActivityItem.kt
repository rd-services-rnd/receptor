package receptor.core.activity

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson

@Serializable
sealed interface ActivityItem {
    @Serializable
    @SerialName("file")
    data class File(val path: String, val stamp: String? = null) : ActivityItem

    @Serializable
    @SerialName("shared_file")
    data class SharedFile(val path: String) : ActivityItem

    @Serializable
    @SerialName("shared_photo")
    data class SharedPhoto(val id: String, val copyPath: String) : ActivityItem

    @Serializable
    @SerialName("saved_media")
    data class SavedMedia(val uri: String) : ActivityItem

    @Serializable
    @SerialName("contact")
    data class Contact(val id: Long) : ActivityItem

    @Serializable
    @SerialName("event")
    data class Event(val id: Long) : ActivityItem

    fun toStored(): String = ReceptorJson.encodeToString(serializer(), this)

    companion object {
        fun parse(stored: String, recordInputFailure: (String) -> Unit): ActivityItem? =
            runCatching { ReceptorJson.decodeFromString(serializer(), stored) }.getOrElse {
                recordInputFailure("Invalid stored activity item")
                null
            }
    }
}

data class ActivitySubject(val item: ActivityItem? = null, val linkId: String? = null)
