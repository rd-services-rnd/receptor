package receptor.core.policy

object SendGate {
    fun shouldAsk(asksForKind: Boolean, asksAfterReading: Boolean, isTainted: Boolean): Boolean =
        asksForKind || (asksAfterReading && isTainted)
}
