extension HealthType {
    var isCountedOnce: Bool {
        switch self {
        case .steps, .distance, .floors, .activeCalories, .totalCalories, .exercise, .sleep: true
        case .heartRate, .restingHeartRate, .heartRateVariability, .vo2Max, .weight, .height, .bodyFat, .nutrition, .hydration,
             .bloodPressure, .bloodGlucose, .oxygenSaturation, .respiratoryRate, .bodyTemperature, .speed, .power: false
        }
    }

    var averageMethod: String {
        let totals = "Receptor adds up each day’s total, then divides by the number of days with data."
        let averages = "Receptor takes each day’s average, then averages those. Every day with data counts the same."
        return switch self {
        case .steps, .floors, .activeCalories, .hydration: totals
        case .distance: "Walking and running distance. \(totals)"
        case .totalCalories: "Active and resting energy together. A day counts only when it has both. \(totals)"
        case .nutrition: "Energy from the food you log. \(totals)"
        case .sleep:
            "Receptor counts each night’s sleep on the day you wake up, from 6 pm the day before to 6 pm, "
                + "then divides by the number of days with data. Time in bed or awake isn’t counted."
        case .exercise:
            "Receptor adds up workout time from start to end, then divides by the number of days with a workout. "
                + "Pauses count as workout time. Workouts that overlap count once."
        case .heartRateVariability: "Heart rate variability is Apple’s SDNN figure. \(averages)"
        case .heartRate, .restingHeartRate, .vo2Max, .weight, .height, .bodyFat,
             .bloodPressure, .bloodGlucose, .oxygenSaturation, .respiratoryRate, .bodyTemperature, .speed, .power: averages
        }
    }
}
