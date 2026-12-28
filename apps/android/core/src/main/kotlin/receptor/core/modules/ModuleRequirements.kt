package receptor.core.modules

data class ModuleNode(
    val packageName: String,
    val serves: Set<ModuleInterface>,
    val requires: Set<ModuleInterface>,
)

sealed interface ModuleTurnOnRefusal {
    data class MissingProvider(val interfaces: Set<ModuleInterface>) : ModuleTurnOnRefusal

    data object Loop : ModuleTurnOnRefusal

    data object ChainTooLong : ModuleTurnOnRefusal
}

object ModuleRequirements {
    const val MAX_CHAIN_MODULES = 3

    data class Selection(val providers: Map<ModuleInterface, String>, val unmet: List<String>)

    fun select(
        current: Map<ModuleInterface, String>,
        on: List<ModuleNode>,
        picked: Map<ModuleInterface, String> = emptyMap(),
    ): Selection {
        var supported = on
        val unmet = mutableListOf<String>()
        while (true) {
            val providers = selectProviders(current, supported, picked)
            val findProvider = toProviderLookup(providers, supported)
            val dropped = supported.filter { module -> module.requires.any { it !in providers } }.ifEmpty {
                supported.filter { isInLoop(it, findProvider) || countChain(it, findProvider) > MAX_CHAIN_MODULES }
            }
            if (dropped.isEmpty()) return Selection(providers, unmet)
            unmet += dropped.map { it.packageName }.sorted()
            supported = supported - dropped.toSet()
        }
    }

    fun listDependents(current: Map<ModuleInterface, String>, on: List<ModuleNode>, leaving: Set<String>): List<String> =
        select(current, on.filterNot { it.packageName in leaving }).unmet

    fun findTurnOnRefusal(
        current: Map<ModuleInterface, String>,
        on: List<ModuleNode>,
        joining: List<ModuleNode>,
        picked: Map<ModuleInterface, String> = emptyMap(),
    ): ModuleTurnOnRefusal? {
        val joiningPackages = joining.mapTo(mutableSetOf()) { it.packageName }
        val others = on.filterNot { it.packageName in joiningPackages }
        val provided = selectProviders(current, others, emptyMap()).keys
        val missing = joining.flatMapTo(linkedSetOf()) { module -> module.requires.filterNot { it in provided } }
        if (missing.isNotEmpty()) return ModuleTurnOnRefusal.MissingProvider(missing)
        val proposed = others + joining
        val findProvider = toProviderLookup(selectProviders(current, proposed, picked), proposed)
        if (proposed.any { isInLoop(it, findProvider) }) return ModuleTurnOnRefusal.Loop
        if (proposed.any { countChain(it, findProvider) > MAX_CHAIN_MODULES }) return ModuleTurnOnRefusal.ChainTooLong
        return null
    }

    private fun selectProviders(
        current: Map<ModuleInterface, String>,
        modules: List<ModuleNode>,
        picked: Map<ModuleInterface, String>,
    ): Map<ModuleInterface, String> =
        ModuleProviders.select(current, modules.map { ModuleProviders.Offer(it.packageName, it.serves) }, picked)

    private fun toProviderLookup(
        providers: Map<ModuleInterface, String>,
        modules: List<ModuleNode>,
    ): (ModuleInterface) -> ModuleNode? {
        val byPackage = modules.associateBy { it.packageName }
        return { key -> providers[key]?.let(byPackage::get) }
    }

    private fun isInLoop(
        module: ModuleNode,
        findProvider: (ModuleInterface) -> ModuleNode?,
        above: Set<String> = emptySet(),
    ): Boolean = module.packageName in above ||
        module.requires.mapNotNull(findProvider).any { isInLoop(it, findProvider, above + module.packageName) }

    private fun countChain(module: ModuleNode, findProvider: (ModuleInterface) -> ModuleNode?): Int =
        1 + (module.requires.mapNotNull(findProvider).maxOfOrNull { countChain(it, findProvider) } ?: 0)
}
