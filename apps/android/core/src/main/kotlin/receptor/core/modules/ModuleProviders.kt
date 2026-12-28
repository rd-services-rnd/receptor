package receptor.core.modules

object ModuleProviders {
    data class Offer(val packageName: String, val interfaces: Set<ModuleInterface>)

    fun select(
        current: Map<ModuleInterface, String>,
        offers: List<Offer>,
        picked: Map<ModuleInterface, String> = emptyMap(),
    ): Map<ModuleInterface, String> = buildMap {
        for (standard in ModuleInterface.Standard.entries) {
            val key = standard.version
            val candidates = offers.filter { key in it.interfaces }.map { it.packageName }.sorted()
            val provider = picked[key]?.takeIf { it in candidates }
                ?: current[key]?.takeIf { it in candidates }
                ?: candidates.firstOrNull()
            if (provider != null) put(key, provider)
        }
    }
}
