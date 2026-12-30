import CoreMotion
import Foundation
import ReceptorCore

final class SystemMotionSource: MotionSource, @unchecked Sendable {
    static let msPerSecond = 1000.0
    static let firstSampleWaitMs: Int64 = 2000
    static let pollMs: Int64 = 20
    static let askSpanSeconds = -60.0

    private let manager = CMMotionManager()
    private let pedometer = CMPedometer()
    private let queue = OperationQueue()

    static var canCountSteps: Bool {
        CMPedometer.isStepCountingAvailable()
    }

    func findAccess() -> IosAccess {
        guard Self.canCountSteps else {
            return .notOnDevice
        }
        return switch CMMotionActivityManager.authorizationStatus() {
        case .notDetermined: .notAsked
        case .restricted: .restricted
        case .denied: .denied
        case .authorized: .granted
        @unknown default: .denied
        }
    }

    func askAccess() async -> IosAccess {
        guard Self.canCountSteps else {
            return findAccess()
        }
        let now = Date()
        await FirstAnswer.wait { answer in
            pedometer.queryPedometerData(from: now.addingTimeInterval(Self.askSpanSeconds), to: now) { _, _ in
                answer(())
            }
        }
        return findAccess()
    }

    func isAvailable(_ type: SensorType) -> Bool {
        switch type {
        case .accelerometer: manager.isAccelerometerAvailable
        case .gyroscope: manager.isGyroAvailable
        case .magnetometer: manager.isMagnetometerAvailable
        case .motion: manager.isDeviceMotionAvailable
        case .barometer: CMAltimeter.isRelativeAltitudeAvailable()
        case .pedometer: Self.canCountSteps
        }
    }

    func read(_ type: SensorType, durationMs: Int64, rate: SensorRate) async -> [SensorSample] {
        let intervalSeconds = Double(rate.intervalMs) / Self.msPerSecond
        let samples = SensorSamples()
        let manager = CMMotionManager()
        let altimeter = CMAltimeter()
        switch type {
        case .pedometer:
            return await readPedometer()
        case .accelerometer:
            manager.accelerometerUpdateInterval = intervalSeconds
            manager.startAccelerometerUpdates(to: queue) { data, _ in
                data.map { samples.append([$0.acceleration.x, $0.acceleration.y, $0.acceleration.z]) }
            }
        case .gyroscope:
            manager.gyroUpdateInterval = intervalSeconds
            manager.startGyroUpdates(to: queue) { data, _ in
                data.map { samples.append([$0.rotationRate.x, $0.rotationRate.y, $0.rotationRate.z]) }
            }
        case .magnetometer:
            manager.magnetometerUpdateInterval = intervalSeconds
            manager.startMagnetometerUpdates(to: queue) { data, _ in
                data.map { samples.append([$0.magneticField.x, $0.magneticField.y, $0.magneticField.z]) }
            }
        case .motion:
            manager.deviceMotionUpdateInterval = intervalSeconds
            manager.startDeviceMotionUpdates(to: queue) { data, _ in
                data.map { samples.append([$0.attitude.roll, $0.attitude.pitch, $0.attitude.yaw]) }
            }
        case .barometer:
            altimeter.startRelativeAltitudeUpdates(to: queue) { data, _ in
                data.map { samples.append([$0.pressure.doubleValue, $0.relativeAltitude.doubleValue]) }
            }
        }
        await wait(for: samples, durationMs: durationMs)
        stop(type, manager: manager, altimeter: altimeter)
        let collected = samples.list()
        return durationMs == 0 ? Array(collected.prefix(1)) : collected
    }

    private func wait(for samples: SensorSamples, durationMs: Int64) async {
        do {
            if durationMs > 0 {
                try await Task.sleep(for: .milliseconds(durationMs))
                return
            }
            var waitedMs: Int64 = 0
            while samples.isEmpty && waitedMs < Self.firstSampleWaitMs {
                try await Task.sleep(for: .milliseconds(Self.pollMs))
                waitedMs += Self.pollMs
            }
        } catch {
            AppLog.record(.sensorWaitEnded)
        }
    }

    private func stop(_ type: SensorType, manager: CMMotionManager, altimeter: CMAltimeter) {
        switch type {
        case .accelerometer: manager.stopAccelerometerUpdates()
        case .gyroscope: manager.stopGyroUpdates()
        case .magnetometer: manager.stopMagnetometerUpdates()
        case .motion: manager.stopDeviceMotionUpdates()
        case .barometer: altimeter.stopRelativeAltitudeUpdates()
        case .pedometer: pedometer.stopUpdates()
        }
    }

    func countSteps(_ day: StepDay) async -> Int? {
        await FirstAnswer.wait { answer in
            pedometer.queryPedometerData(from: CommandTime.toDate(day.startMs), to: CommandTime.toDate(day.endMs)) { data, _ in
                answer(data?.numberOfSteps.intValue)
            }
        }
    }

    private func readPedometer() async -> [SensorSample] {
        let now = Date()
        let midnight = Calendar.current.startOfDay(for: now)
        return await FirstAnswer.wait { answer in
            pedometer.queryPedometerData(from: midnight, to: now) { data, _ in
                guard let data else {
                    answer([])
                    return
                }
                let values = [
                    data.numberOfSteps.doubleValue,
                    data.distance?.doubleValue ?? 0,
                    data.floorsAscended?.doubleValue ?? 0,
                    data.floorsDescended?.doubleValue ?? 0,
                ]
                answer([SensorSample(timeMs: CommandTime.toMs(now), values: values)])
            }
        }
    }
}

private final class SensorSamples: @unchecked Sendable {
    private let lock = NSLock()
    private var samples: [SensorSample] = []

    var isEmpty: Bool {
        lock.withLock { samples.isEmpty }
    }

    func append(_ values: [Double]) {
        let sample = SensorSample(timeMs: CommandTime.toMs(Date()), values: values)
        lock.withLock { samples.append(sample) }
    }

    func list() -> [SensorSample] {
        lock.withLock { samples }
    }
}
