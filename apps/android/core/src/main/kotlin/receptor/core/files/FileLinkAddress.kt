package receptor.core.files

import receptor.core.connection.HostedKind
import receptor.core.gateway.GatewayRoute
import receptor.core.http.BodyLimit
import receptor.core.http.PublicAddress

sealed interface FileLinkAddress {
    val uploadNote: String?

    fun buildDownloadUrl(token: String, name: String): String

    fun buildUploadUrl(token: String): String

    data class Direct(val base: String) : FileLinkAddress {
        override val uploadNote: String? = null

        override fun buildDownloadUrl(token: String, name: String): String = "$base$DOWNLOAD_PATH/$token/${PathSegment.encode(name)}"

        override fun buildUploadUrl(token: String): String = "$base$UPLOAD_PATH/$token"
    }

    data class Gateway(val origin: String, val route: GatewayRoute) : FileLinkAddress {
        override val uploadNote: String = FileSize.toUploadLimitText(BodyLimit.GATEWAY_UPLOAD.maxBytes)

        override fun buildDownloadUrl(token: String, name: String): String = "$origin$DOWNLOAD_PATH/${route.buildRouted(token)}/${PathSegment.encode(name)}"

        override fun buildUploadUrl(token: String): String = "$origin$UPLOAD_PATH/${route.buildRouted(token)}"
    }

    companion object {
        const val DOWNLOAD_PATH = "/f"
        const val UPLOAD_PATH = "/u"
        private const val MCP_SUFFIX = "/mcp"

        fun find(sources: PublicAddress.Sources, gatewayRoute: GatewayRoute?, tailnetBase: String?): FileLinkAddress? =
            findGateway(sources, gatewayRoute) ?: tailnetBase?.takeIf { it.isNotBlank() }?.let(::Direct)

        private fun findGateway(sources: PublicAddress.Sources, gatewayRoute: GatewayRoute?): Gateway? {
            if (sources.hostedKind !is HostedKind.Gateway || gatewayRoute == null) return null
            val reported = sources.reportedHostedUrl?.takeIf { it.isNotBlank() } ?: return null
            return Gateway(reported.removeSuffix(MCP_SUFFIX).trimEnd('/'), gatewayRoute)
        }
    }
}
