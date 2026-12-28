package receptor.server.files

import io.ktor.http.cio.CIOMultipartDataBase
import io.ktor.http.content.MultiPartData
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlin.coroutines.CoroutineContext

@OptIn(InternalAPI::class)
internal fun readMultipartFrom(context: CoroutineContext, body: ByteReadChannel, contentType: String, bodyBytes: Long, formFieldLimitBytes: Long): MultiPartData =
    CIOMultipartDataBase(context, body, contentType, bodyBytes, formFieldLimitBytes)
