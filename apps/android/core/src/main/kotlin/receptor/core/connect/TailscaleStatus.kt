package receptor.core.connect

enum class TailscaleStatus {
    MISSING,
    OFF,
    CONNECTED,
    ;

    companion object {
        fun decide(isInstalled: Boolean, tailnetIp: String?): TailscaleStatus = when {
            !isInstalled -> MISSING
            tailnetIp == null -> OFF
            else -> CONNECTED
        }
    }
}
