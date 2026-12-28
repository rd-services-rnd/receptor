import Foundation

public struct HealthRange: Sendable, Equatable {
    public let startMs: Int64
    public let endMs: Int64

    public init(startMs: Int64, endMs: Int64) {
        self.startMs = startMs
        self.endMs = endMs
    }
}

public enum HealthSleepStage: String, Sendable, Equatable, Hashable, CaseIterable {
    case inBed = "in_bed"
    case awake = "awake"
    case asleep = "asleep"
    case core = "core"
    case deep = "deep"
    case rem = "rem"
    case unknown = "unknown"

    var isAsleep: Bool {
        switch self {
        case .asleep, .core, .deep, .rem: true
        case .inBed, .awake, .unknown: false
        }
    }
}

public struct HealthWorkout: Sendable, Equatable {
    public let activity: String
    public let title: String?
    public let notes: String?
    public let energyKcal: Double?
    public let distanceM: Double?

    public init(activity: String, title: String?, notes: String?, energyKcal: Double?, distanceM: Double?) {
        self.activity = activity
        self.title = title
        self.notes = notes
        self.energyKcal = energyKcal
        self.distanceM = distanceM
    }
}

public struct HealthNutrients: Sendable, Equatable {
    public let kcal: Double?
    public let proteinG: Double?
    public let carbsG: Double?
    public let fatG: Double?

    public init(kcal: Double?, proteinG: Double?, carbsG: Double?, fatG: Double?) {
        self.kcal = kcal
        self.proteinG = proteinG
        self.carbsG = carbsG
        self.fatG = fatG
    }

    public var isEmpty: Bool {
        kcal == nil && proteinG == nil && carbsG == nil && fatG == nil
    }
}

public enum HealthRecordBody: Sendable, Equatable {
    case amount(HealthType, Double)
    case bloodPressure(systolicMmHg: Double, diastolicMmHg: Double)
    case sleep(HealthSleepStage)
    case exercise(HealthWorkout)
    case nutrition(HealthNutrients, name: String?)
}

public struct HealthRecord: Sendable, Equatable {
    public let startMs: Int64
    public let endMs: Int64
    public let source: String
    public let body: HealthRecordBody

    public init(startMs: Int64, endMs: Int64, source: String, body: HealthRecordBody) {
        self.startMs = startMs
        self.endMs = endMs
        self.source = source
        self.body = body
    }
}

public struct HealthDayTotal: Sendable, Equatable {
    public let dayStartMs: Int64
    public let sum: Double?
    public let average: Double?
    public let minimum: Double?
    public let maximum: Double?
    public let sources: [String]

    public init(dayStartMs: Int64, sum: Double?, average: Double?, minimum: Double?, maximum: Double?, sources: [String]) {
        self.dayStartMs = dayStartMs
        self.sum = sum
        self.average = average
        self.minimum = minimum
        self.maximum = maximum
        self.sources = sources
    }
}
