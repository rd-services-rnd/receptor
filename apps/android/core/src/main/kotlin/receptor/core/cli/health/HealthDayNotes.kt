package receptor.core.cli.health

import java.time.LocalDate

object HealthDayNotes {
    const val ENOUGH_DAYS = 3

    fun countComplete(hasData: Map<LocalDate, Boolean>, today: LocalDate): Int = hasData.count { (day, isKnown) -> isKnown && day < today }

    fun hasEnough(hasData: Map<LocalDate, Boolean>, today: LocalDate): Boolean = countComplete(hasData, today) >= ENOUGH_DAYS

    fun list(hasData: Map<LocalDate, Boolean>, today: LocalDate): List<String> = buildList {
        if (hasData.isEmpty()) {
            add("Note: Health Connect has no record for these days. That isn't zero, so say there's nothing to go on yet.")
            return@buildList
        }
        if (today in hasData) add("Note: today isn't over, so leave it out of an average.")
        if (hasData.containsValue(false)) add("Note: a day with no value has no record. That isn't zero, so leave it out of an average.")
        if (!hasEnough(hasData, today)) add("Note: fewer than $ENOUGH_DAYS complete days, so there isn't enough yet for an average.")
    }
}
