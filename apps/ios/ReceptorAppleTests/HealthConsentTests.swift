import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct HealthConsentTests {
    private final class Permission: HealthPermitting, @unchecked Sendable {
        private let lock = NSLock()
        private var asks = 0

        var askCount: Int {
            lock.withLock { asks }
        }

        func isAvailable() -> Bool {
            true
        }

        func findAccess() async -> HealthAccess {
            .notAsked
        }

        func askAccess() async -> HealthAccess {
            lock.withLock { asks += 1 }
            return .asked
        }
    }

    private func buildModel(_ temporary: TemporaryFolder, answer: BiometricOutcome = .approved) -> OwnerModel {
        let clock = FixedClock(nowValueMs: CapabilityFixture.nowMs)
        return OwnerModel(
            ownerStore: FileOwnerStore(folder: temporary.folder),
            oauthStore: InMemoryOAuthStore(),
            audit: AuditLog(store: InMemoryAuditStore(), clock: clock),
            biometric: CountingBiometric(answer: answer),
            clock: clock,
            status: FileStatusPublisher(folder: temporary.folder)
        )
    }

    @Test func iosIsAskedOnlyAfterTheOwnerAgrees() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = buildModel(temporary)
        let permission = Permission()
        model.healthPermission = permission

        #expect(!model.state.usableDeviceAbilities.contains(.health))
        #expect(permission.askCount == 0)
        #expect(await model.agreeToHealth(with: AgentChoices()) == .proven)
        #expect(permission.askCount == 1)
        #expect(model.state.usableDeviceAbilities.contains(.health))

        #expect(await model.stopSharing(.health) == .proven)
        #expect(!model.state.hasHealthConsent)
    }

    @Test func agreeingSavesTheChosenAgentsWithOneFaceCheck() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": [], "codex": [.health]])
        let permission = Permission()
        fixture.model.healthPermission = permission
        var choices = AgentChoices(startingAgentId: "claude")
        choices.set(try #require(fixture.model.findAgent("codex")), isOn: false)

        #expect(await fixture.model.agreeToHealth(with: choices) == .proven)
        #expect(fixture.biometric.askCount == 1)
        #expect(permission.askCount == 1)
        #expect(fixture.model.state.usableDeviceAbilities == [.health])
        #expect(fixture.model.state.findAgent("claude")?.abilities == [.health])
        #expect(fixture.model.state.findAgent("codex")?.abilities == [])
    }

    @Test func aFailedFaceCheckAsksIosNothing() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = buildModel(temporary, answer: .failed)
        let permission = Permission()
        model.healthPermission = permission

        #expect(await model.agreeToHealth(with: AgentChoices()) == .notProven(.failed))
        #expect(permission.askCount == 0)
        #expect(!model.state.hasHealthConsent)
    }

    @Test func welcomeOffersAppleHealthBetweenPersonalDataAndPhotosOnlyWhereItExists() {
        #expect(AbilityGroup.listOffered { _ in true } == [.personal, .health, .media, .other])
        #expect(AbilityGroup.listOffered { $0 != .health } == [.personal, .media, .other])
        #expect(AbilityGroup.health.abilities == [.health])
    }
}
