public enum SensorRate: String, CaseIterable, Sendable, Equatable {
    case normal = "normal"
    case ui = "ui"
    case game = "game"
    case fastest = "fastest"

    static let option = "rate"
    static let choices = allCases.map(\.rawValue).joined(separator: "|")

    public var intervalMs: Int {
        switch self {
        case .normal: 200
        case .ui: 60
        case .game: 20
        case .fastest: 10
        }
    }

    public static func parse(_ args: ParsedArgs) throws -> SensorRate {
        guard let text = args.findOpt(option) else {
            return .normal
        }
        guard let rate = SensorRate(rawValue: text) else {
            throw UsageError("--rate is normal, ui, game or fastest")
        }
        return rate
    }
}
