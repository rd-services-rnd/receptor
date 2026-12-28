package app.receptor.module.places

internal class PlacesRegistration(val token: String, private val startedNs: Long) {
    fun accepts(candidate: String?, id: Int, registered: Set<Int>) = candidate == token && id in registered

    fun acceptsFix(elapsedNs: Long) = elapsedNs >= startedNs
}
