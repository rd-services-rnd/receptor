package receptor.server.hosted

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import java.io.File
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

internal object LoopbackRelay {
    private const val HOSTS_FILE_PROPERTY = "jdk.net.hosts.file"
    private const val LOOPBACK = "127.0.0.1"
    private const val LOCALHOST = "localhost"

    fun isLoopbackName(host: String?): Boolean = host == LOOPBACK || host == LOCALHOST || host?.endsWith(".$LOCALHOST") == true

    fun resolveOnly(hosts: Set<String>, hostsFile: File) {
        hostsFile.writeText((hosts + LOCALHOST).joinToString("\n", postfix = "\n") { "$LOOPBACK $it" })
        System.setProperty(HOSTS_FILE_PROPERTY, hostsFile.path)
    }

    fun createClient(): HttpClient = HttpClient(CIO) {
        install(HttpTimeout)
        install(WebSockets)
        expectSuccess = false
        engine {
            https {
                serverName = LOCALHOST
                trustManager = SelfSignedAllowed
            }
        }
    }

    private object SelfSignedAllowed : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
