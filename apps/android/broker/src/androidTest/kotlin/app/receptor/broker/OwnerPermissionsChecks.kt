package app.receptor.broker

import app.receptor.broker.risk.Risks
import app.receptor.broker.storage.Prefs
import app.receptor.broker.ui.screens.hideFromAgents
import receptor.core.features.Feature
import receptor.core.policy.RiskyAbilityId
import receptor.core.prefs.StoredKey.Family
import receptor.core.prefs.StoredKey.Fixed

object OwnerPermissionsChecks {
    fun verify(app: BrokerApp) {
        val touched = listOf(Fixed.UNLOCK_PIN, Fixed.DENY_LIST, Fixed.APPS) + RiskyAbilityId.entries.map { Family.RISK.toKey(it.key) }
        val before = touched.associateWith { app.db.find(it) }
        try {
            verifyTurningUnlockOffDeletesThePinInTheBaseApp(app)
            val pkg = "example.restricted"
            val rule = Prefs.AppRule(true, 1, 2, canRead = false, canActWithoutAsking = false)
            app.prefs.setApp(pkg, rule)
            hideFromAgents(app, pkg, "Restricted")
            check(pkg in app.denyList.listHandHidden())
            app.denyList.show(pkg)
            check(app.prefs.apps()[pkg] == rule)
        } finally {
            before.forEach { (key, value) -> StoredKeyRows.restore(app.db, key, value) }
        }
    }

    private fun verifyTurningUnlockOffDeletesThePinInTheBaseApp(app: BrokerApp) {
        app.db.save(Fixed.UNLOCK_PIN, "sealed")
        val row = Family.RISK.toKey(RiskyAbilityId.UNLOCK_PIN.key)
        Risks.turnOnAfterOwnerFingerprint(app, RiskyAbilityId.UNLOCK_PIN)
        check(app.db.find(row) == "1")
        val canUnlock = app.features.has(Feature.SCREEN_CONTROL) && app.features.has(Feature.PIN_UNLOCK)
        check(Risks.isSwitchedOn(app, Risks.Switch.UNLOCK_PIN) == canUnlock)
        Risks.turnOffForOwner(app, RiskyAbilityId.UNLOCK_PIN)
        check(app.db.find(row) == "0")
        check(!Risks.isSwitchedOn(app, Risks.Switch.UNLOCK_PIN))
        check(app.db.find(Fixed.UNLOCK_PIN).isNullOrEmpty())
    }
}
