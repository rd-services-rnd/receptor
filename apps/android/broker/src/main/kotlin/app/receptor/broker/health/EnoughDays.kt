package app.receptor.broker.health

import app.receptor.broker.BrokerApp
import receptor.core.cli.health.HealthDayNotes
import java.time.LocalDate
import java.time.ZoneId

private const val RECENT_DAYS = 7L

internal suspend fun hasEnoughDays(app: BrokerApp, type: String): Boolean {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val rows = DailyHealth(healthClient(app), zone).listRows(dailyHealthMeasures.getValue(type), today.minusDays(RECENT_DAYS), today.minusDays(1))
    return HealthDayNotes.hasEnough(rows.associate { it.date to it.hasData }, today)
}
