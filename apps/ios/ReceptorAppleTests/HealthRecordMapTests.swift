import HealthKit
import ReceptorCore
import Testing
@testable import Receptor

struct HealthRecordMapTests {
    private static let moment = CommandTime.toDate(CapabilityFixture.nowMs)

    private static func buildSample(_ identifier: HKQuantityTypeIdentifier, _ value: Double, _ unit: String) -> HKQuantitySample {
        let quantity = HKQuantity(unit: HKUnit(from: unit), doubleValue: value)
        return HKQuantitySample(type: HKQuantityType(identifier), quantity: quantity, start: moment, end: moment)
    }

    @Test(arguments: [
        (HKQuantityTypeIdentifier.bloodGlucose, HealthType.bloodGlucose, 97, "mg/dL", 5.384),
        (.oxygenSaturation, .oxygenSaturation, 0.97, "%", 97),
        (.respiratoryRate, .respiratoryRate, 0.25, "count/s", 15),
        (.bodyTemperature, .bodyTemperature, 98.6, "degF", 37),
        (.walkingSpeed, .speed, 1.25, "m/s", 1.25),
        (.runningSpeed, .speed, 9.9, "km/hr", 2.75),
        (.cyclingSpeed, .speed, 7.5, "m/s", 7.5),
        (.runningPower, .power, 210, "W", 210),
        (.cyclingPower, .power, 0.18, "kW", 180),
    ] as [(HKQuantityTypeIdentifier, HealthType, Double, String, Double)])
    func aReadingIsConvertedToHealthConnectsUnit(
        identifier: HKQuantityTypeIdentifier, type: HealthType, value: Double, unit: String, expected: Double
    ) throws {
        let sample = Self.buildSample(identifier, value, unit)
        guard case .amount(let found, let shown) = try #require(HealthRecordMap.find(sample, type: type)).body else {
            Issue.record("not an amount")
            return
        }
        #expect(found == type)
        #expect(abs(shown - expected) < 0.001)
        #expect(HealthStoreTypes.listReadable(type).contains(HKQuantityType(identifier)))
    }

    @Test func aBloodPressureReadingKeepsBothValuesTogether() throws {
        let systolic = Self.buildSample(.bloodPressureSystolic, 120, "mmHg")
        let diastolic = Self.buildSample(.bloodPressureDiastolic, 80, "mmHg")
        let type = HKCorrelationType(.bloodPressure)
        let both = HKCorrelation(type: type, start: Self.moment, end: Self.moment, objects: [systolic, diastolic])

        #expect(HealthRecordMap.find(both, type: .bloodPressure)?.body == .bloodPressure(systolicMmHg: 120, diastolicMmHg: 80))
    }

    @Test func iosIsNeverAskedForACorrelation() {
        #expect(!HealthStoreTypes.readable.contains { $0 is HKCorrelationType })
        #expect(HealthStoreTypes.listQueried(.bloodPressure) == [HKCorrelationType(.bloodPressure)])
    }
}
