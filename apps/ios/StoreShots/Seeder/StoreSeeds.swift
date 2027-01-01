import HealthKit

struct StoreSeeds {
    static let sampleTypes: Set<HKSampleType> = [
        HKQuantityType(.stepCount),
        HKQuantityType(.distanceWalkingRunning),
        HKQuantityType(.restingHeartRate),
        HKQuantityType(.bodyMass),
        HKCategoryType(.sleepAnalysis),
        HKObjectType.workoutType(),
    ]
    private static let walks: [(hour: Int, minutes: Int, share: Double)] = [(8, 50, 0.3), (12, 40, 0.25), (18, 70, 0.45)]
    private static let workoutHour = 17

    let store: HKHealthStore

    func save() async throws {
        let days = StoreHistory.daysAgo.map { daysAgo in
            StoreHistory(
                daysAgo: daysAgo,
                weekday: Calendar(identifier: .gregorian).component(.weekday, from: SeedDay.toDate(daysAgo: daysAgo, hour: 12))
            )
        }
        try await store.save(days.flatMap(buildSamples))
        for day in days {
            if let workout = day.workout {
                try await save(workout, daysAgo: day.daysAgo)
            }
        }
    }

    private func buildSamples(_ day: StoreHistory) -> [HKSample] {
        buildWalks(day) + [buildSleep(day), buildRestingRate(day)] + [buildWeight(day)].compactMap { $0 }
    }

    private func buildWalks(_ day: StoreHistory) -> [HKSample] {
        Self.walks.flatMap { walk in
            let start = SeedDay.toDate(daysAgo: day.daysAgo, hour: walk.hour)
            let end = start.addingTimeInterval(Double(walk.minutes) * 60)
            return [
                buildAmount(.stepCount, (Double(day.steps) * walk.share).rounded(), .count(), start: start, end: end),
                buildAmount(.distanceWalkingRunning, day.distanceM * walk.share, .meter(), start: start, end: end),
            ]
        }
    }

    private func buildSleep(_ day: StoreHistory) -> HKSample {
        let bedtime = day.bedtime
        let start = SeedDay.toDate(daysAgo: day.daysAgo + 1, hour: bedtime.minuteOfDay / 60, minute: bedtime.minuteOfDay % 60)
        return HKCategorySample(
            type: HKCategoryType(.sleepAnalysis),
            value: HKCategoryValueSleepAnalysis.asleepUnspecified.rawValue,
            start: start,
            end: start.addingTimeInterval(Double(bedtime.asleepMinutes) * 60)
        )
    }

    private func buildRestingRate(_ day: StoreHistory) -> HKSample {
        let time = SeedDay.toDate(daysAgo: day.daysAgo, hour: 8)
        return buildAmount(.restingHeartRate, Double(day.restingBeats), HKUnit(from: "count/min"), start: time, end: time)
    }

    private func buildWeight(_ day: StoreHistory) -> HKSample? {
        let time = SeedDay.toDate(daysAgo: day.daysAgo, hour: 7, minute: 10)
        return day.weightKg.map { buildAmount(.bodyMass, $0, .gramUnit(with: .kilo), start: time, end: time) }
    }

    private func save(_ workout: StoreHistory.Workout, daysAgo: Int) async throws {
        let configuration = HKWorkoutConfiguration()
        configuration.activityType = switch workout.kind {
        case .run: .running
        case .ride: .cycling
        case .strength: .traditionalStrengthTraining
        }
        let start = SeedDay.toDate(daysAgo: daysAgo, hour: Self.workoutHour)
        let builder = HKWorkoutBuilder(healthStore: store, configuration: configuration, device: nil)
        try await builder.beginCollection(at: start)
        try await builder.endCollection(at: start.addingTimeInterval(Double(workout.minutes) * 60))
        _ = try await builder.finishWorkout()
    }

    private func buildAmount(
        _ identifier: HKQuantityTypeIdentifier,
        _ value: Double,
        _ unit: HKUnit,
        start: Date,
        end: Date
    ) -> HKSample {
        HKQuantitySample(type: HKQuantityType(identifier), quantity: HKQuantity(unit: unit, doubleValue: value), start: start, end: end)
    }
}
