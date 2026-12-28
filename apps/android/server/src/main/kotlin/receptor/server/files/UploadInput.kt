package receptor.server.files

import io.ktor.http.ContentType

internal sealed interface UploadInput {
    data object Multipart : UploadInput
    data class Raw(val name: UploadName) : UploadInput

    companion object {
        fun parse(contentType: ContentType, pathName: () -> String?, queryName: () -> String?): UploadInput =
            if (contentType.match(ContentType.MultiPart.FormData)) Multipart
            else Raw(UploadName.parse(pathName() ?: queryName()))
    }
}
