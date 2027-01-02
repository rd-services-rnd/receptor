package app.receptor.broker.upgrade

import android.database.sqlite.SQLiteDatabase
import app.receptor.broker.storage.upgradeCamera

interface UpgradeStep {
    val name: String
    val fromVersion: Int
    val toVersion: Int get() = fromVersion + 1

    fun runOn(db: SQLiteDatabase)
}

enum class BrokerUpgrade(override val fromVersion: Int, private val step: (SQLiteDatabase) -> Unit) : UpgradeStep {
    ADD_ACTIVITY_ITEMS(fromVersion = 23, ::addActivityItems),
    SAVE_COLLECTED_AT(fromVersion = 24, ::saveCollectedAt),
    SAVE_SETUP_PLACE(fromVersion = 25, ::saveSetupPlace),
    CAMERA_ACCESS(fromVersion = 26, ::upgradeCamera),
    ;

    override fun runOn(db: SQLiteDatabase) = step(db)
}
