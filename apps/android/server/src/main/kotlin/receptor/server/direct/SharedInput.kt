package receptor.server.direct

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI

@OptIn(InternalAPI::class)
internal class SharedInput(private val input: ByteReadChannel) : ByteReadChannel by input {
    override fun cancel(cause: Throwable?) = Unit
}
