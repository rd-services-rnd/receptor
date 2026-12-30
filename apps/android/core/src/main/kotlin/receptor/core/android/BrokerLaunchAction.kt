package receptor.core.android

import receptor.core.gateway.GatewaySignIn
import receptor.core.connection.RelayProposal

sealed interface BrokerLaunchAction {
    data object Unchanged : BrokerLaunchAction
    data class AddRelay(val link: String) : BrokerLaunchAction

    data class GatewayAddress(val dataString: String?) : BrokerLaunchAction

    data class Open(val destination: BrokerOpenInput) : BrokerLaunchAction

    data class StepDown(val connectionId: String) : BrokerLaunchAction

    data class ReviewFileRequest(val requestId: String) : BrokerLaunchAction

    data class ReviewPermissionRequest(val requestId: String) : BrokerLaunchAction

    companion object {
        const val EXTRA_STEP_DOWN = "step_down"
        const val EXTRA_FILE_REQUEST = "file_request"
        const val EXTRA_PERMISSION_REQUEST = "permission_request"

        fun resolve(
            dataString: String?,
            openExtra: String?,
            stepDownExtra: String?,
            fileRequestExtra: String?,
            isRecreated: Boolean,
            isFromHistory: Boolean,
            permissionRequestExtra: String? = null,
        ): BrokerLaunchAction {
            if (isRecreated || isFromHistory) return Unchanged
            if (dataString != null && dataString.length <= RelayProposal.MAX_LINK_CHARS && dataString.startsWith(RelayProposal.PREFIX)) return AddRelay(dataString)
            if (GatewaySignIn.isAppAddress(dataString)) return GatewayAddress(dataString)
            if (!stepDownExtra.isNullOrBlank()) return StepDown(stepDownExtra)
            if (!fileRequestExtra.isNullOrBlank()) return ReviewFileRequest(fileRequestExtra)
            if (!permissionRequestExtra.isNullOrBlank()) return ReviewPermissionRequest(permissionRequestExtra)
            return when (val open = BrokerOpenInput.parse(openExtra)) {
                BrokerOpenInput.UNCHANGED -> Unchanged
                else -> Open(open)
            }
        }
    }
}
