package receptor.core.policy

import receptor.core.cli.Outbound

sealed interface AgentChange {
    fun plan(before: AgentRecord): AgentPlan

    companion object {
        fun listModesNeedingFingerprint(before: AgentRecord): List<AgentMode> =
            AgentMode.entries.filter { UseMode(it).plan(before).needsFingerprint }
    }

    data class UseMode(val mode: AgentMode) : AgentChange {
        override fun plan(before: AgentRecord): AgentPlan = AgentPlan.build(before, AgentRecord.build(mode))
    }

    data class NarrowTo(val mode: AgentMode) : AgentChange {
        override fun plan(before: AgentRecord): AgentPlan {
            val target = before.settings.toNoWiderThan(mode.settings)
            val choice = when (target) {
                before.settings -> before.choice
                mode.settings -> ModeChoice.Named(mode)
                else -> ModeChoice.Custom
            }
            return AgentPlan.build(before, AgentRecord(choice, target))
        }
    }

    sealed interface Single : AgentChange {
        fun applyTo(settings: AgentSettings): AgentSettings

        override fun plan(before: AgentRecord): AgentPlan {
            val after = applyTo(before.settings)
            if (after == before.settings) return AgentPlan.build(before, before)
            return AgentPlan.build(before, AgentRecord(ModeChoice.Custom, after))
        }
    }

    data class SetAsking(val kind: Outbound, val isOn: Boolean) : Single {
        override fun applyTo(settings: AgentSettings) = settings.copy(asking = if (isOn) settings.asking + kind else settings.asking - kind)
    }

    data class SetAsksAfterReading(val isOn: Boolean) : Single {
        override fun applyTo(settings: AgentSettings) = settings.copy(asksAfterReading = isOn)
    }

    data class SetAnyApp(val isOn: Boolean) : Single {
        override fun applyTo(settings: AgentSettings) = settings.copy(canUseAnyApp = isOn)
    }

    data class SetActs(val isOn: Boolean) : Single {
        override fun applyTo(settings: AgentSettings) = settings.copy(canAct = isOn)
    }

    data class SetAsksEveryStep(val isOn: Boolean) : Single {
        override fun applyTo(settings: AgentSettings) =
            if (isOn) SetCode(false).applyTo(settings).copy(asksEveryStep = true) else settings.copy(asksEveryStep = false)
    }

    data class SetCode(val isOn: Boolean) : Single {
        override fun applyTo(settings: AgentSettings) = when {
            isOn == settings.code.runsCode -> settings
            !isOn -> settings.copy(code = CodeAccess.NONE, internet = InternetAccess.OFF)
            !AgentSettings.matchesAskingAndCode(settings.asksEveryStep, CodeAccess.OFFLINE) -> settings
            else -> settings.copy(code = CodeAccess.OFFLINE, internet = InternetAccess.OFF)
        }
    }

    data class SetRiskyAbility(val ability: RiskyAbilityId, val isOn: Boolean) : Single {
        override fun applyTo(settings: AgentSettings) =
            settings.copy(riskyAbilities = if (isOn) settings.riskyAbilities + ability else settings.riskyAbilities - ability)
    }

    data class SetInternet(val access: InternetAccess) : Single {
        override fun applyTo(settings: AgentSettings) =
            if (!settings.code.runsCode) settings
            else settings.copy(
                code = if (access == InternetAccess.ANY_SITE) CodeAccess.ONLINE else CodeAccess.OFFLINE,
                internet = access,
            )
    }
}
