package receptor.core.http

class HttpOriginInput private constructor(
    val isTailnet: Boolean,
    val requestHost: String,
) {
    companion object {
        fun parse(peerAddress: String, requestHost: String): HttpOriginInput =
            HttpOriginInput(isTailnetAddress(peerAddress), requestHost)
    }
}
