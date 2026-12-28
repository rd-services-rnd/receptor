struct HealthDay: Sendable, Equatable {
    enum Detail: Sendable, Equatable {
        case none
        case spread(minimum: Double?, maximum: Double?)
        case energy(active: Double?, resting: Double?)
        case workouts(count: Int?)
        case nutrients(HealthNutrients)
    }

    let day: CalendarDay
    let value: Double?
    let sources: [String]
    let detail: Detail

    init(day: CalendarDay, value: Double?, sources: [String], detail: Detail = .none) {
        self.day = day
        self.value = value
        self.sources = sources
        self.detail = detail
    }

    var hasData: Bool {
        if case .nutrients(let nutrients) = detail {
            return !nutrients.isEmpty
        }
        return value != nil
    }
}
