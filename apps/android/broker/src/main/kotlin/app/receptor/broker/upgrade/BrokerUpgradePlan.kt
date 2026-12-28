package app.receptor.broker.upgrade

import app.receptor.broker.storage.BrokerSchema

sealed interface BrokerUpgradePlan {
    data class Run(val steps: List<UpgradeStep>) : BrokerUpgradePlan

    data class Refuse(val refusal: UpgradeRefusal) : BrokerUpgradePlan

    companion object {
        fun build(oldVersion: Int, newVersion: Int, steps: List<UpgradeStep> = BrokerUpgrade.entries): BrokerUpgradePlan {
            if (oldVersion > newVersion) return Refuse(UpgradeRefusal.NEWER_THAN_THIS_BUILD)
            if (oldVersion < BrokerSchema.OLDEST_UPGRADABLE_VERSION) return Refuse(UpgradeRefusal.TOO_OLD_FOR_THIS_BUILD)
            val path = steps.filter { it.fromVersion in oldVersion until newVersion }.sortedBy { it.fromVersion }
            if (path.map { it.fromVersion } != (oldVersion until newVersion).toList()) return Refuse(UpgradeRefusal.STEP_MISSING)
            return Run(path)
        }
    }
}

enum class UpgradeRefusal(val message: String) {
    NEWER_THAN_THIS_BUILD("Broker database is newer than this build"),
    TOO_OLD_FOR_THIS_BUILD("Broker database is too old for this build"),
    STEP_MISSING("Broker database upgrade step is missing"),
}
