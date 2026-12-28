enum HealthAverageBasis: Sendable, Equatable {
    case dayTotals
    case dayAverages
    case hoursAsleep
    case workoutMinutes

    var isTotal: Bool {
        self != .dayAverages
    }

    var text: String {
        switch self {
        case .dayTotals: "each recorded day's total"
        case .dayAverages: "each recorded day's average, every day counting the same"
        case .hoursAsleep: "hours asleep on each recorded day, from 6 pm the day before to 6 pm"
        case .workoutMinutes: "workout minutes on days with a workout"
        }
    }
}

extension HealthDailyMeasure {
    var averageBasis: HealthAverageBasis {
        switch self {
        case .sum, .energyTotal, .nutrition: .dayTotals
        case .average, .spread: .dayAverages
        case .sleep: .hoursAsleep
        case .workouts: .workoutMinutes
        }
    }
}

extension HealthType {
    func roundFigure(_ value: Double) -> Double {
        (value * figureStepsPerUnit).rounded() / figureStepsPerUnit
    }

    private var figureStepsPerUnit: Double {
        switch self {
        case .steps, .activeCalories, .totalCalories, .exercise, .nutrition: 1
        case .heartRate, .restingHeartRate, .heartRateVariability: 1
        case .distance: 0.1
        case .sleep: 60
        case .floors, .vo2Max, .weight, .bodyFat, .bloodGlucose, .oxygenSaturation, .respiratoryRate, .bodyTemperature: 10
        case .bloodPressure, .power: 1
        case .height, .hydration, .speed: 100
        }
    }
}
