import Foundation

struct HealthDays: Sendable {
    let source: any HealthReading
    let zone: TimeZone
    let sleepDay: HealthSleepDay

    func list(_ measure: HealthDailyMeasure, first: CalendarDay, last: CalendarDay) async throws -> [HealthDay] {
        let days = (0...first.countDays(to: last)).map { first.adding(days: $0) }
        let range = HealthRange(startMs: first.toRange(in: zone).startMs, endMs: last.toRange(in: zone).endMs)
        switch measure {
        case .sum(let quantity):
            let totals = try await getTotals(quantity, range: range)
            return days.map { buildDay($0, value: totals[$0]?.sum, sources: totals[$0]?.sources) }
        case .average(let quantity):
            let totals = try await getTotals(quantity, range: range)
            return days.map { buildDay($0, value: totals[$0]?.average, sources: totals[$0]?.sources) }
        case .spread(let quantity):
            let totals = try await getTotals(quantity, range: range)
            return days.map { buildSpreadDay($0, total: totals[$0]) }
        case .energyTotal:
            let active = try await getTotals(.activeEnergy, range: range)
            let resting = try await getTotals(.restingEnergy, range: range)
            return days.map { buildEnergyDay($0, active: active[$0], resting: resting[$0]) }
        case .sleep:
            return try await listSleep(days)
        case .workouts:
            let records = try await source.listRecords(.exercise, range: range, limit: nil)
            let workouts = HealthExercise(records)
            return days.map { buildWorkoutDay($0, workouts: workouts, records: records) }
        case .nutrition:
            let kcal = try await getTotals(.dietaryEnergy, range: range)
            let protein = try await getTotals(.protein, range: range)
            let carbs = try await getTotals(.carbohydrate, range: range)
            let fat = try await getTotals(.fat, range: range)
            return days.map { buildNutritionDay($0, kcal: kcal[$0], protein: protein[$0], carbs: carbs[$0], fat: fat[$0]) }
        }
    }

    private func listSleep(_ days: [CalendarDay]) async throws -> [HealthDay] {
        let ranges = days.map { sleepDay.toRange($0, in: zone) }
        guard let first = ranges.first, let last = ranges.last else {
            return []
        }
        let records = try await source.listRecords(.sleep, range: HealthRange(startMs: first.startMs, endMs: last.endMs), limit: nil)
        let asleep = HealthSleep(records)
        return zip(days, ranges).map { day, range in
            buildDay(day, value: asleep.findHours(within: range), sources: listSources(records, within: range))
        }
    }

    private func getTotals(_ quantity: HealthQuantity, range: HealthRange) async throws -> [CalendarDay: HealthDayTotal] {
        let totals = try await source.listDayTotals(quantity, range: range, zone: zone)
        return Dictionary(
            totals.map { (CalendarDay.build(HealthTimes.toDate($0.dayStartMs), zone: zone), $0) },
            uniquingKeysWith: { first, _ in first }
        )
    }

    private func buildDay(_ day: CalendarDay, value: Double?, sources: [String]?) -> HealthDay {
        HealthDay(day: day, value: value, sources: value == nil ? [] : sources ?? [])
    }

    private func buildSpreadDay(_ day: CalendarDay, total: HealthDayTotal?) -> HealthDay {
        HealthDay(
            day: day,
            value: total?.average,
            sources: total?.sources ?? [],
            detail: .spread(minimum: total?.minimum, maximum: total?.maximum)
        )
    }

    private func buildEnergyDay(_ day: CalendarDay, active: HealthDayTotal?, resting: HealthDayTotal?) -> HealthDay {
        let total: Double? = if let active = active?.sum, let resting = resting?.sum { active + resting } else { nil }
        return HealthDay(
            day: day,
            value: total,
            sources: Self.mergeSources([active, resting]),
            detail: .energy(active: active?.sum, resting: resting?.sum)
        )
    }

    private func buildWorkoutDay(_ day: CalendarDay, workouts: HealthExercise, records: [HealthRecord]) -> HealthDay {
        let range = day.toRange(in: zone)
        let minutes = workouts.findMinutes(within: range)
        return HealthDay(
            day: day,
            value: minutes,
            sources: minutes == nil ? [] : listSources(records, within: range),
            detail: .workouts(count: minutes == nil ? nil : workouts.countStarted(within: range))
        )
    }

    private func buildNutritionDay(
        _ day: CalendarDay,
        kcal: HealthDayTotal?,
        protein: HealthDayTotal?,
        carbs: HealthDayTotal?,
        fat: HealthDayTotal?
    ) -> HealthDay {
        HealthDay(
            day: day,
            value: kcal?.sum,
            sources: Self.mergeSources([kcal, protein, carbs, fat]),
            detail: .nutrients(HealthNutrients(kcal: kcal?.sum, proteinG: protein?.sum, carbsG: carbs?.sum, fatG: fat?.sum))
        )
    }

    private func listSources(_ records: [HealthRecord], within range: HealthRange) -> [String] {
        Set(records.filter { $0.startMs < range.endMs && $0.endMs > range.startMs }.map(\.source)).sorted()
    }

    private static func mergeSources(_ totals: [HealthDayTotal?]) -> [String] {
        Set(totals.flatMap { $0?.sources ?? [] }).sorted()
    }
}
