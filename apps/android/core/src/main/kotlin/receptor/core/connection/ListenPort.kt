package receptor.core.connection

object PortNumber {
    const val PRIVATE = 8977
    const val PUBLIC = 8978
}

enum class ListenPort(val key: String, val number: Int) {
    THIS_PHONE("this_phone", PortNumber.PRIVATE),
    TAILNET("tailnet", PortNumber.PRIVATE),
    WEB_ADDRESS("web_address", PortNumber.PUBLIC),
    ;

    companion object {
        fun toWire(ports: Set<ListenPort>): String = ports.sorted().joinToString(" ") { it.key }

        fun parse(text: String?): Set<ListenPort> {
            val keys = text?.split(' ').orEmpty().toSet()
            return entries.filterTo(LinkedHashSet()) { it.key in keys }
        }
    }
}
