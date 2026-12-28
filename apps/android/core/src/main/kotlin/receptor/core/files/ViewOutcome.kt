package receptor.core.files

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface ViewOutcome {
    @Serializable @SerialName("outside")
    data class OutsideRoots(val path: String) : ViewOutcome

    @Serializable @SerialName("missing")
    data class Missing(val path: String) : ViewOutcome

    @Serializable @SerialName("folder")
    data class Folder(val path: String) : ViewOutcome

    @Serializable @SerialName("unreadable")
    data class Unreadable(val path: String) : ViewOutcome

    @Serializable @SerialName("undecodable")
    data class Undecodable(val path: String) : ViewOutcome

    @Serializable @SerialName("binary")
    data class Binary(val path: String, val sizeBytes: Long) : ViewOutcome

    @Serializable @SerialName("input_refused")
    data class InputRefused(val message: String) : ViewOutcome

    @Serializable @SerialName("image")
    data class Image(
        val path: String,
        val mimeType: String,
        val width: Int,
        val height: Int,
        val sourceWidth: Int,
        val sourceHeight: Int,
        val crop: List<Int>? = null,
    ) : ViewOutcome

    @Serializable @SerialName("text")
    data class Text(val first: Int, val last: Int, val more: Boolean, val cut: Boolean) : ViewOutcome
}
