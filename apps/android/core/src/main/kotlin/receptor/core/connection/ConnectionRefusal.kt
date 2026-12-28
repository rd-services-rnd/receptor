package receptor.core.connection

import kotlinx.serialization.Serializable

@Serializable
data class ConnectionRefusal(val atMs: Long, val reason: PhoneRefusal)
