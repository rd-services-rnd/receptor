package receptor.core.abilities

import kotlinx.serialization.Serializable
import receptor.core.approval.OwnerRequest
import receptor.core.shared.RequestWords

@Serializable
data class PermissionRequest(
    override val id: String,
    override val connectionId: String,
    val abilities: Set<AbilityId>,
    val words: RequestWords,
    override val expiresAtMs: Long,
    val declined: Set<AbilityId> = emptySet(),
    override val answeredAtMs: Long? = null,
) : OwnerRequest {
    override val isAnswered: Boolean get() = answeredAtMs != null
    override val isDeclined: Boolean get() = declined.isNotEmpty()
    val isWhollyDeclined: Boolean get() = declined.containsAll(abilities)

    companion object {
        const val MAX_ABILITIES = 3

        fun build(id: String, connectionId: String, abilities: Set<AbilityId>, words: RequestWords, askedAtMs: Long) =
            PermissionRequest(id, connectionId, abilities, words, askedAtMs + OwnerRequest.OPEN_MS)
    }
}
