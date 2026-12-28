import Foundation

public enum HealthExerciseKind: String, Sendable, Equatable, CaseIterable {
    case strength = "strength"
    case weightlifting = "weightlifting"
    case walking = "walking"
    case running = "running"
    case cycling = "cycling"
    case swimming = "swimming"
    case hiit = "hiit"
    case yoga = "yoga"
    case other = "other"

    public static var choices: String {
        allCases.map(\.rawValue).joined(separator: "|")
    }

    var label: String {
        switch self {
        case .strength: "Strength training"
        case .weightlifting: "Weightlifting"
        case .walking: "Walking"
        case .running: "Running"
        case .cycling: "Cycling"
        case .swimming: "Swimming"
        case .hiit: "High-intensity interval training"
        case .yoga: "Yoga"
        case .other: "Other"
        }
    }
}

public enum HealthEntryBody: Sendable, Equatable {
    case weight(kg: Double)
    case bodyFat(percent: Double)
    case exercise(kind: HealthExerciseKind, title: String?, notes: String?)
    case nutrition(HealthNutrients, name: String?)

    public var type: HealthType {
        switch self {
        case .weight: .weight
        case .bodyFat: .bodyFat
        case .exercise: .exercise
        case .nutrition: .nutrition
        }
    }
}

public struct HealthEntry: Sendable, Equatable {
    public let body: HealthEntryBody
    public let startMs: Int64
    public let endMs: Int64

    public init(body: HealthEntryBody, startMs: Int64, endMs: Int64) {
        self.body = body
        self.startMs = startMs
        self.endMs = endMs
    }
}

public struct HealthStoredEntry: Sendable, Equatable {
    public let key: String
    public let entry: HealthEntry

    public init(key: String, entry: HealthEntry) {
        self.key = key
        self.entry = entry
    }

    public static func toStoredAmount(_ value: Double) -> Double {
        HealthText.round(value, places: 3)
    }
}

struct HealthDraft: Sendable, Equatable {
    let id: String
    let entry: HealthEntry

    var key: String {
        HealthOwners.buildKey(entry.body.type, id: id)
    }
}
