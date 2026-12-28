package app.receptor.broker

import app.receptor.broker.storage.Db
import app.receptor.broker.storage.Prefs
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.prefs.StoredKey.Family
import receptor.core.prefs.StoredKey
import receptor.core.prefs.StoredAgent
import receptor.core.prefs.SetupStep
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.abilities.AbilityId
import receptor.core.wire.TrafficPath

object StoredPreferencesChecks {
    fun verify(db: Db) {
        val prefs = Prefs(db, { 0L }) { Features.BASE }
        check(prefs.ownerName == "the owner")
        check(prefs.findAgent("c1") == null)
        check(AbilityId.entries.none(prefs::isAbilityOn))
        check(prefs.chosen(AbilityId.HEALTH).isEmpty())
        check(prefs.apps().isEmpty())
        check(prefs.traffic(TrafficPath.LOCAL) == 0L)
        check(listOf(prefs.hostedKind, prefs.gatewayUrl, prefs.hostedControl, prefs.hostedUrl).all { it == "" })
        val rows = listOf("", " ", "0", "1", "01", "true", "false", " 1", "1 ", "-1", "+1", "bad", "\n", " app \napp\n\nother\n")
        for (stored in rows) {
            readUnchanged(db, Fixed.OWNER_NAME, stored) { check(prefs.ownerName == stored.takeIf { it.isNotBlank() }.let { it ?: "the owner" }) }
            readUnchanged(db, Family.AGENT.toKey("c1"), stored) { check(prefs.findAgent("c1") == null) }
            readUnchanged(db, Family.ABILITY.toKey(AbilityId.SENSORS.key), stored) {
                check(prefs.isAbilityOn(AbilityId.SENSORS) == (stored == "1"))
            }
            readUnchanged(db, Family.CHOSEN.toKey(AbilityId.HEALTH.key), stored) { check(prefs.chosen(AbilityId.HEALTH) == stored.split('\n').filter { it.isNotEmpty() }.toSet()) }
            readUnchanged(db, Fixed.SETUP_DONE, stored) { check(prefs.setupDone == (stored == "1")) }
            readUnchanged(db, Family.SETUP_SKIP.toKey(SetupStep.TILE.key), stored) { check(prefs.isStepSkipped(SetupStep.TILE) == (stored == "1")) }
        }
        val times = listOf("", "bad", " 1", "1 ", "1.0", "+1", "-1", "0", "123", Long.MIN_VALUE.toString(), Long.MAX_VALUE.toString(), "9223372036854775808")
        for (stored in times) readUnchanged(db, Family.TRAFFIC.toKey(TrafficPath.LOCAL.key), stored) { check(prefs.traffic(TrafficPath.LOCAL) == (stored.toLongOrNull() ?: 0L)) }
        val apps = listOf(
            "{}" to emptyMap(),
            "{\"p\":{\"allowed\":true,\"decidedAt\":123}}" to mapOf("p" to Prefs.AppRule(true, 123)),
            "{\"p\":{\"allowed\":false,\"decidedAt\":-1,\"lastUsed\":9,\"future\":0}}" to mapOf("p" to Prefs.AppRule(false, -1, 9)),
            "{\"p\":{\"allowed\":true,\"decidedAt\":1},\"p\":{\"allowed\":false,\"decidedAt\":2}}" to mapOf("p" to Prefs.AppRule(false, 2)),
            "" to emptyMap(), "null" to emptyMap(), "[]" to emptyMap(), "{\"p\":{}}" to emptyMap(),
            "{\"p\":{\"allowed\":true,\"decidedAt\":null}}" to emptyMap(),
            "{\"p\":{\"allowed\":true,\"decidedAt\":1},\"q\":{}}" to emptyMap(),
        )
        for ((stored, expected) in apps) readUnchanged(db, Fixed.APPS, stored) { check(prefs.apps() == expected) }
        for (stored in rows) {
            readUnchanged(db, Fixed.HOSTED_KIND, stored) { check(prefs.hostedKind == stored) }
            readUnchanged(db, Fixed.GATEWAY_URL, stored) { check(prefs.gatewayUrl == stored) }
            readUnchanged(db, Fixed.HOSTED_CONTROL, stored) { check(prefs.hostedControl == stored) }
            readUnchanged(db, Fixed.HOSTED_URL, stored) { check(prefs.hostedUrl == stored) }
        }
        prefs.ownerName = " Test "
        check(db.find(Fixed.OWNER_NAME) == "Test")
        check(!prefs.saveAgent("c1", AgentRecord.build(AgentMode.CAREFUL)))
        check(prefs.findAgent("c1") == null)
        prefs.setAbility(AbilityId.SENSORS, true)
        check(db.find(Family.ABILITY.toKey(AbilityId.SENSORS.key)) == "1")
        prefs.setChosen(AbilityId.HEALTH, setOf("z", "a"))
        check(db.find(Family.CHOSEN.toKey(AbilityId.HEALTH.key)) == "a\nz")
        db.save(Fixed.APPS, "{}")
        prefs.setApp("p", Prefs.AppRule(true, 123))
        check(db.find(Fixed.APPS) == "{\"p\":{\"allowed\":true,\"decidedAt\":123,\"lastUsed\":0,\"canRead\":true,\"canAct\":true,\"canActWithoutAsking\":true}}")
        prefs.setApp("p", null)
        check(db.find(Fixed.APPS) == "{}")
        db.save(Family.TRAFFIC.toKey(TrafficPath.LOCAL.key), "bad")
        prefs.setTraffic(TrafficPath.LOCAL, 0)
        check(db.find(Family.TRAFFIC.toKey(TrafficPath.LOCAL.key)) == "bad")
        prefs.setTraffic(TrafficPath.LOCAL, 1)
        check(db.find(Family.TRAFFIC.toKey(TrafficPath.LOCAL.key)) == "1")
        prefs.setTraffic(TrafficPath.LOCAL, -1)
        check(db.find(Family.TRAFFIC.toKey(TrafficPath.LOCAL.key)) == "1")
        verifyLiveFeatures(db)
    }

    private fun verifyLiveFeatures(db: Db) {
        val record = AgentRecord.build(AgentMode.TRUSTED)
        val stored = StoredAgent.toStored(record)
        var features = Features(setOf(Feature.CODE))
        val prefs = Prefs(db, { 0L }) { features }
        readUnchanged(db, Family.AGENT.toKey("c1"), stored) {
            check(prefs.findAgent("c1") == record)
            features = Features.BASE
            check(prefs.findAgent("c1") == Features.BASE.toAllowed(record))
            features = Features(setOf(Feature.CODE))
            check(prefs.findAgent("c1") == record)
        }
    }

    private fun readUnchanged(db: Db, key: StoredKey, stored: String, read: () -> Unit) {
        db.save(key, stored)
        read()
        check(db.find(key) == stored) { "Reading a preference rewrote its row" }
    }
}
