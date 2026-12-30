import Foundation
import ReceptorCore

enum SensorType: String, CaseIterable, Sendable {
    case accelerometer = "accelerometer"
    case gyroscope = "gyroscope"
    case magnetometer = "magnetometer"
    case motion = "motion"
    case barometer = "barometer"
    case pedometer = "pedometer"

    var name: String {
        switch self {
        case .accelerometer: "Acceleration in g, x y z"
        case .gyroscope: "Rotation rate in radians a second, x y z"
        case .magnetometer: "Magnetic field in microtesla, x y z"
        case .motion: "Attitude in radians, roll pitch yaw"
        case .barometer: "Air pressure in kPa, and height change in metres"
        case .pedometer: "Steps, distance in metres, floors up and down, since midnight"
        }
    }

    var unit: String {
        switch self {
        case .accelerometer: "g"
        case .gyroscope: "rad/s"
        case .magnetometer: "uT"
        case .motion: "rad"
        case .barometer: "kPa,m"
        case .pedometer: "steps,m,floors,floors"
        }
    }

    var needsMotionAccess: Bool {
        self == .barometer || self == .pedometer
    }
}

struct SensorSample: Sendable, Equatable {
    let timeMs: Int64
    let values: [Double]
}

protocol MotionSource: IosAccessSource {
    func isAvailable(_ type: SensorType) -> Bool
    func read(_ type: SensorType, durationMs: Int64, rate: SensorRate) async -> [SensorSample]
    func countSteps(_ day: StepDay) async -> Int?
}
