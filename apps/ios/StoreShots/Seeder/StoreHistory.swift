import Foundation

struct StoreHistory {
    static let daysAgo = 1...60

    struct Workout: Equatable {
        enum Kind {
            case run
            case ride
            case strength
        }

        let kind: Kind
        let minutes: Int
    }

    struct Bedtime: Equatable {
        let minuteOfDay: Int
        let asleepMinutes: Int
    }

    private static let metresPerStep = 0.72
    private static let saturday = 7
    private static let sunday = 1
    private static let daysBetweenMissedWeights = 9

    let daysAgo: Int
    let weekday: Int

    var steps: Int {
        let usual = switch weekday {
        case Self.saturday: 10_900.0
        case Self.sunday: 6_400.0
        default: 8_300.0
        }
        let walked = usual + vary(1, by: 1_700) + (daysAgo <= 30 ? 350 : 0)
        return Int(walked.rounded())
    }

    var distanceM: Double {
        (Double(steps) * (Self.metresPerStep + vary(2, by: 0.03))).rounded()
    }

    var bedtime: Bedtime {
        let isLateNight = weekday == Self.saturday || weekday == Self.sunday
        let start = 22 * 60 + 35 + (isLateNight ? 45 : 0)
        return Bedtime(
            minuteOfDay: start + Int(vary(3, by: 22).rounded()),
            asleepMinutes: (isLateNight ? 462 : 436) + Int(vary(4, by: 34).rounded())
        )
    }

    var restingBeats: Int {
        58 + Int(vary(5, by: 2.4).rounded())
    }

    var weightKg: Double? {
        daysAgo.isMultiple(of: Self.daysBetweenMissedWeights) ? nil : ((71.8 + vary(6, by: 0.35)) * 10).rounded() / 10
    }

    var workout: Workout? {
        let minutes = Int(vary(7, by: 8).rounded())
        return switch weekday {
        case 3: Workout(kind: .run, minutes: 34 + minutes)
        case 5: Workout(kind: .strength, minutes: 42 + minutes)
        case Self.saturday: Workout(kind: .ride, minutes: 66 + minutes)
        default: nil
        }
    }

    private func vary(_ measure: Int, by most: Double) -> Double {
        let scattered = sin(Double(daysAgo) * 12.9898 + Double(measure) * 78.233) * 43_758.5453
        return ((scattered - scattered.rounded(.down)) * 2 - 1) * most
    }
}
