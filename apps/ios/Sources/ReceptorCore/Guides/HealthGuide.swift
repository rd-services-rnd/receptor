public enum HealthGuide {
    public static func buildReadList() -> String {
        HealthType.allCases.map { type in
            findNote(type).map { "\(type.key) (\($0))" } ?? type.key
        }.joined(separator: ", ")
    }

    private static func findNote(_ type: HealthType) -> String? {
        switch type {
        case .totalCalories: "daily only"
        case .heartRateVariability: "SDNN, not RMSSD"
        default: nil
        }
    }
}
