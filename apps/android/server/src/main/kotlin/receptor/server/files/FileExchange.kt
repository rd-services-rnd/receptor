package receptor.server.files

import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.content.MultiPartData
import io.ktor.http.defaultForFile
import io.ktor.http.defaultForFileExtension
import io.ktor.utils.io.ByteReadChannel
import java.io.Closeable
import java.io.File
import receptor.server.http.HttpExchange
import receptor.server.mcp.OpenedFile

internal sealed interface Download : Closeable {
    val fileName: String
    val contentType: ContentType

    override fun close() = Unit

    fun buildDisposition(): String = ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, fileName).toString()

    data class WholeFile(val file: File) : Download {
        override val fileName: String get() = file.name
        override val contentType: ContentType get() = ContentType.defaultForFile(file)
    }

    class SandboxFile(override val fileName: String, val opened: OpenedFile) : Download {
        override val contentType: ContentType get() = ContentType.defaultForFileExtension(fileName.substringAfterLast('.', ""))

        override fun close() = opened.close()
    }

    data class ZippedFolder(val folder: File) : Download {
        override val fileName: String get() = folder.name + ".zip"
        override val contentType: ContentType get() = ContentType.Application.Zip
    }
}

internal interface FileExchange : HttpExchange {
    val uploadLimitBytes: Long?

    fun contentType(): ContentType
    fun declaredBodyBytes(): Long?
    suspend fun receiveMultipart(formFieldLimitBytes: Long): MultiPartData
    suspend fun receiveRawBody(): ByteReadChannel
    suspend fun respondDownload(download: Download)
}
