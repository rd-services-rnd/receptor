enum HealthDailyRow {
    static func build(_ day: HealthDay, type: HealthType) -> HealthRow {
        let date = JsonValue.string(day.day.text)
        let value = HealthText.rounded(day.value)
        let unit = type.dailyUnit.map(JsonValue.string)
        let measure = type.dailyMeasure.map(JsonValue.string)
        let sources = JsonValue.array(day.sources.map(JsonValue.string))
        switch day.detail {
        case .none:
            return HealthRow(["date": date, "value": value, "unit": unit, "measure": measure, "sources": sources])
        case .spread(let minimum, let maximum):
            return HealthRow([
                "date": date,
                "avg": value,
                "min": HealthText.rounded(minimum),
                "max": HealthText.rounded(maximum),
                "unit": unit,
                "sources": sources,
            ])
        case .energy(let active, let resting):
            return HealthRow([
                "date": date,
                "value": value,
                "active": HealthText.rounded(active),
                "resting": HealthText.rounded(resting),
                "unit": unit,
                "measure": measure,
                "sources": sources,
            ])
        case .workouts(let count):
            let shownCount = count.map { JsonValue.int(Int64($0)) } ?? .null
            return HealthRow([
                "date": date, "value": value, "count": shownCount, "unit": unit, "measure": measure, "sources": sources,
            ])
        case .nutrients(let nutrients):
            return HealthRow([
                "date": date,
                "value": value,
                "unit": unit,
                "protein_g": HealthText.rounded(nutrients.proteinG),
                "carbohydrate_g": HealthText.rounded(nutrients.carbsG),
                "fat_g": HealthText.rounded(nutrients.fatG),
                "sources": sources,
            ])
        }
    }
}
