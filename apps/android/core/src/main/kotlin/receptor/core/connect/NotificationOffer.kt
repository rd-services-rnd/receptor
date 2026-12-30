package receptor.core.connect

enum class NotificationOffer {
    NOT_NEEDED,
    OFFER,
    OFF;

    companion object {
        fun decide(isOn: Boolean, isPermitted: Boolean, wasOffered: Boolean): NotificationOffer = when {
            isOn -> NOT_NEEDED
            isPermitted || wasOffered -> OFF
            else -> OFFER
        }
    }
}
