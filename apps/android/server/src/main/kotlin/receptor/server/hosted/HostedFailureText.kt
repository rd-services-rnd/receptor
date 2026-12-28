package receptor.server.hosted

import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException as KtorSocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import javax.net.ssl.SSLException

internal object HostedFailureText {
    const val DNS = "Can't find Receptor's servers on this network"
    const val TLS = "Couldn't make a secure connection to Receptor's servers"
    const val TIMEOUT = "Receptor's servers didn't answer in time"
    const val UNREACHABLE = "Can't reach Receptor's servers on this network"

    fun describe(ex: Throwable): String {
        val chain = generateSequence(ex) { it.cause }.take(10).toList()
        if (chain.any { it is UnresolvedAddressException || it is UnknownHostException }) return DNS
        if (chain.any { it is SSLException }) return TLS
        if (chain.any { it is SocketTimeoutException || it is ConnectTimeoutException || it is KtorSocketTimeoutException || it is HttpRequestTimeoutException }) return TIMEOUT
        if (chain.any { it is IOException }) return UNREACHABLE
        if (ex is HostedEnrolmentReply.Failed) return ex.ownerText
        return UNREACHABLE
    }
}
