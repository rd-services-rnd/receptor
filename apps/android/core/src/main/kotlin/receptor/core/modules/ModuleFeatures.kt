package receptor.core.modules

import receptor.core.features.Features

object ModuleFeatures {
    fun fromInterfaces(interfaces: Set<ModuleInterface>): Features {
        val present = ModuleInterface.Standard.entries
            .filter { it.version in interfaces }
            .mapTo(mutableSetOf()) { it.feature }
        return if (present.isEmpty()) Features.BASE else Features(present)
    }

    fun fromEvaluations(
        evaluations: Collection<ModuleEvaluation>,
        providers: Map<ModuleInterface, String>,
    ): Features {
        val interfaces = evaluations.flatMapTo(mutableSetOf()) { module ->
            module.effectiveInterfaces.filter { providers[it] == module.packageName }
        }
        return fromInterfaces(interfaces)
    }
}
