import HealthKit
import SwiftUI

@main
struct SeederApp: App {
    @State private var status = SeederScreen.working

    var body: some Scene {
        WindowGroup {
            Text(status)
                .font(.footnote)
                .accessibilityIdentifier(SeederScreen.status)
                .task { status = await seed() }
        }
    }

    private func seed() async -> String {
        let store = HKHealthStore()
        do {
            try await store.requestAuthorization(toShare: StoreSeeds.sampleTypes, read: [])
            try await StoreSeeds(store: store).save()
            return SeederScreen.seeded
        } catch {
            return SeederScreen.failurePrefix + "\(error)"
        }
    }
}
