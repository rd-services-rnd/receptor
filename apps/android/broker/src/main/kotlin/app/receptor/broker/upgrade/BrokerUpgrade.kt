package app.receptor.broker.upgrade

import android.database.sqlite.SQLiteDatabase

interface UpgradeStep {
    val name: String
    val fromVersion: Int
    val toVersion: Int get() = fromVersion + 1

    fun runOn(db: SQLiteDatabase)
}

enum class BrokerUpgrade(override val fromVersion: Int, private val step: (SQLiteDatabase) -> Unit) : UpgradeStep {
    ADD_ACTIVITY_ITEMS(fromVersion = 23, ::addActivityItems),
    ;

    override fun runOn(db: SQLiteDatabase) = step(db)
}
