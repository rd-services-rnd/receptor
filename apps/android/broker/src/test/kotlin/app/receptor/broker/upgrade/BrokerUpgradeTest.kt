package app.receptor.broker.upgrade

import android.database.sqlite.SQLiteDatabase
import app.receptor.broker.storage.BrokerSchema
import kotlin.test.Test
import kotlin.test.assertEquals

class BrokerUpgradeTest {
    private data class ExampleStep(override val fromVersion: Int) : UpgradeStep {
        override val name = "EXAMPLE_$fromVersion"
        override fun runOn(db: SQLiteDatabase) = Unit
    }

    private val oldest = BrokerSchema.OLDEST_UPGRADABLE_VERSION
    private val examples = listOf(ExampleStep(oldest), ExampleStep(oldest + 1), ExampleStep(oldest + 2))

    @Test fun stepsRunOneVersionAtATimeFromTheOldestUpgradableVersionToTheCurrentOne() {
        assertEquals((oldest until BrokerSchema.VERSION).toList(), BrokerUpgrade.entries.map { it.fromVersion })
    }

    @Test fun anUpgradeRunsEveryStepBetweenTheTwoVersionsInOrder() {
        assertEquals(BrokerUpgradePlan.Run(examples), BrokerUpgradePlan.build(oldest, oldest + 3, examples.reversed()))
    }

    @Test fun anUpgradeRunsOnlyTheStepsFromTheStoredVersion() {
        assertEquals(BrokerUpgradePlan.Run(examples.drop(1)), BrokerUpgradePlan.build(oldest + 1, oldest + 3, examples))
    }

    @Test fun aDatabaseOlderThanTheOldestUpgradableVersionIsRefusedNotWiped() {
        val refused = BrokerUpgradePlan.Refuse(UpgradeRefusal.TOO_OLD_FOR_THIS_BUILD)
        assertEquals(refused, BrokerUpgradePlan.build(oldest - 1, BrokerSchema.VERSION))
        assertEquals(refused, BrokerUpgradePlan.build(oldest - 1, oldest + 3, listOf(ExampleStep(oldest - 1)) + examples))
    }

    @Test fun aDatabaseFromANewerBuildIsRefusedNotWiped() {
        assertEquals(
            BrokerUpgradePlan.Refuse(UpgradeRefusal.NEWER_THAN_THIS_BUILD),
            BrokerUpgradePlan.build(BrokerSchema.VERSION + 1, BrokerSchema.VERSION),
        )
    }

    @Test fun aMissingStepIsRefusedNotSkipped() {
        for (missing in examples) {
            assertEquals(
                BrokerUpgradePlan.Refuse(UpgradeRefusal.STEP_MISSING),
                BrokerUpgradePlan.build(oldest, oldest + 3, examples - missing),
            )
        }
    }
}
