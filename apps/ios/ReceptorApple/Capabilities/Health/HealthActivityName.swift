import HealthKit
import ReceptorCore

enum HealthActivityName {
    static func build(_ activity: HKWorkoutActivityType) -> String {
        find(activity) ?? "apple_activity_\(activity.rawValue)"
    }

    static func toActivity(_ kind: HealthExerciseKind) -> HKWorkoutActivityType {
        switch kind {
        case .strength: .functionalStrengthTraining
        case .weightlifting: .traditionalStrengthTraining
        case .walking: .walking
        case .running: .running
        case .cycling: .cycling
        case .swimming: .swimming
        case .hiit: .highIntensityIntervalTraining
        case .yoga: .yoga
        case .other: .other
        }
    }

    static func findKind(_ activity: HKWorkoutActivityType) -> HealthExerciseKind? {
        HealthExerciseKind.allCases.first { toActivity($0) == activity }
    }

    private static func find(_ activity: HKWorkoutActivityType) -> String? {
        switch activity {
        case .walking: "walking"
        case .running: "running"
        case .cycling: "cycling"
        case .swimming: "swimming"
        case .hiking: "hiking"
        case .yoga: "yoga"
        case .pilates: "pilates"
        case .functionalStrengthTraining: "strength_training"
        case .traditionalStrengthTraining: "weightlifting"
        case .coreTraining: "core_training"
        case .highIntensityIntervalTraining: "high_intensity_interval_training"
        case .crossTraining: "cross_training"
        case .mixedCardio: "mixed_cardio"
        case .elliptical: "elliptical"
        case .rowing: "rowing"
        case .stairClimbing: "stair_climbing"
        case .stairs: "stairs"
        case .stepTraining: "step_training"
        case .flexibility: "flexibility"
        case .cooldown: "cooldown"
        case .mindAndBody: "mind_and_body"
        case .taiChi: "tai_chi"
        case .barre: "barre"
        case .cardioDance: "cardio_dance"
        case .socialDance: "social_dance"
        case .jumpRope: "jump_rope"
        case .kickboxing: "kickboxing"
        case .boxing: "boxing"
        case .martialArts: "martial_arts"
        case .climbing: "climbing"
        case .golf: "golf"
        case .tennis: "tennis"
        case .tableTennis: "table_tennis"
        case .badminton: "badminton"
        case .squash: "squash"
        case .pickleball: "pickleball"
        case .soccer: "soccer"
        case .basketball: "basketball"
        case .volleyball: "volleyball"
        case .cricket: "cricket"
        case .rugby: "rugby"
        case .hockey: "hockey"
        case .baseball: "baseball"
        case .australianFootball: "australian_football"
        case .americanFootball: "american_football"
        case .skatingSports: "skating"
        case .downhillSkiing: "downhill_skiing"
        case .crossCountrySkiing: "cross_country_skiing"
        case .snowboarding: "snowboarding"
        case .surfingSports: "surfing"
        case .paddleSports: "paddle_sports"
        case .sailing: "sailing"
        case .waterFitness: "water_fitness"
        case .waterPolo: "water_polo"
        case .underwaterDiving: "underwater_diving"
        case .equestrianSports: "equestrian_sports"
        case .wheelchairWalkPace: "wheelchair_walk_pace"
        case .wheelchairRunPace: "wheelchair_run_pace"
        case .handCycling: "hand_cycling"
        case .swimBikeRun: "swim_bike_run"
        case .play: "play"
        case .other: "other"
        default: nil
        }
    }
}
