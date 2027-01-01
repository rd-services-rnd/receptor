import DeclaredAgeRange
import Foundation
import Observation

@MainActor
@Observable
final class AgeCheck {
    enum Decision: String {
        case adult
        case underAge
        case unknown

        static func from(lower: Int?, upper: Int?) -> Self {
            if let lower, lower >= minimumAge { return .adult }
            if let upper, upper < minimumAge { return .underAge }
            return .unknown
        }
    }

    nonisolated static let minimumAge = 18
    private let keychain: KeychainStore
    private var decision = Decision.unknown
    private var hasChecked = false
    private var unansweredThisLaunch = false
    private var isChecking = false
    @ObservationIgnored var onAccessChange: (@MainActor () async -> Void)?

    func enterBackground() {
        hasChecked = false
    }

    var isBlocked: Bool { decision == .underAge }

    init(keychain: KeychainStore = KeychainStore()) {
        self.keychain = keychain
        do {
            if let data = try keychain.find(.ageDecision) {
                decision = Decision(rawValue: String(decoding: data, as: UTF8.self)) ?? .unknown
            }
        } catch {
            AppLog.record(.ageReadFailed)
        }
    }

    nonisolated static func isRequired() async throws -> Bool {
        if #available(iOS 26.4, *) {
            return try await AgeRangeService.shared.requiredRegulatoryFeatures.contains(.declaredAgeRangeRequired)
        }
        if #available(iOS 26.2, *) {
            return try await AgeRangeService.shared.isEligibleForAgeFeatures
        }
        return false
    }

    func check(
        canPresent: () -> Bool = { true },
        isRequired: () async throws -> Bool = AgeCheck.isRequired,
        ask: (Int) async throws -> Decision
    ) async {
        guard !hasChecked, !unansweredThisLaunch, !isChecking, canPresent() else { return }
        isChecking = true
        defer { isChecking = false }
        let wasBlocked = isBlocked
        hasChecked = true
        do {
            guard try await isRequired() else { return }
            guard canPresent() else { return }
            let answer = try await ask(Self.minimumAge)
            guard answer != .unknown else {
                unansweredThisLaunch = true
                return
            }
            decision = answer
        } catch {
            unansweredThisLaunch = true
            AppLog.record(.ageCheckFailed)
            return
        }
        do {
            if isBlocked {
                try keychain.save(Data(decision.rawValue.utf8), for: .ageDecision)
            } else {
                try keychain.delete(.ageDecision)
            }
        } catch {
            AppLog.record(.ageSaveFailed)
        }
        if wasBlocked != isBlocked {
            await onAccessChange?()
        }
    }
}
