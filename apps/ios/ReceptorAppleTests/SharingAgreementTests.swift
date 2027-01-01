import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
final class SharingAgreementTests {
    private let temporary: TemporaryFolder
    private let keychain = KeychainStore(service: "app.receptor.ios.tests.\(UUID().uuidString)")

    init() throws {
        temporary = try TemporaryFolder()
    }

    deinit {
        for key in [KeychainKey.gatewaySignIn, .addressContext, .linkedAccount, .hostedEnrolment] {
            try? keychain.delete(key)
        }
        temporary.delete()
    }

    @Test(arguments: [nil, SharingConsent.Choice.deny], [false, true])
    func approvingTheAccountInSetUpIsTheNewestAnswer(earlier: SharingConsent.Choice?, restarts: Bool) async throws {
        let consent = SharingConsent(folder: temporary.folder)
        if let earlier { consent.save(earlier) }
        let address = buildAddress(consent)
        let shown = try await comeBack(to: address, from: .connect)
        #expect(consent.choice == earlier)
        #expect(await address.confirm(shown) == .proven)
        #expect(consent.choice == .allow)
        #expect(try await finishLink(address, consent, restarts: restarts) == .allow)
    }

    @Test(arguments: [nil, SharingConsent.Choice.deny], [false, true])
    func refusingSharingAfterTheApprovalStays(earlier: SharingConsent.Choice?, restarts: Bool) async throws {
        let consent = SharingConsent(folder: temporary.folder)
        if let earlier { consent.save(earlier) }
        let address = buildAddress(consent)
        let shown = try await comeBack(to: address, from: .connect)
        #expect(await address.confirm(shown) == .proven)
        consent.save(.deny)
        #expect(try await finishLink(address, consent, restarts: restarts) == .deny)
    }

    @Test(arguments: [nil, SharingConsent.Choice.deny])
    func anAccountThatWasNotApprovedAgreesToNothing(earlier: SharingConsent.Choice?) async throws {
        let consent = SharingConsent(folder: temporary.folder)
        if let earlier { consent.save(earlier) }
        let address = buildAddress(consent, answer: .cancelled)
        let shown = try await comeBack(to: address, from: .connect)
        #expect(await address.confirm(shown) == .notProven(.cancelled))
        #expect(consent.choice == earlier)
    }

    @Test(arguments: [nil, SharingConsent.Choice.deny], [false, true])
    func signingInFromSettingsAgreesToNothing(earlier: SharingConsent.Choice?, restarts: Bool) async throws {
        let consent = SharingConsent(folder: temporary.folder)
        if let earlier { consent.save(earlier) }
        let address = buildAddress(consent)
        let shown = try await comeBack(to: address, from: .settings)
        #expect(await address.confirm(shown) == .proven)
        #expect(try await finishLink(address, consent, restarts: restarts) == earlier)
    }

    private func buildAddress(_ consent: SharingConsent, answer: BiometricOutcome = .approved) -> AddressModel {
        let owner = OwnerModelAskTests.buildModel(folder: temporary.folder, biometric: CountingBiometric(answer: answer))
        return Self.buildAddress(owner: owner, consent: consent, keychain: keychain, folder: temporary.folder)
    }

    static func buildAddress(
        owner: OwnerModel, consent: SharingConsent, keychain: KeychainStore, folder: StorageFolder
    ) -> AddressModel {
        AddressModel(
            wake: PushWake(findAddress: { _, _ in nil }, enrolAddress: { _, _, _ in nil }),
            endpoint: .shipped,
            enrolments: KeychainEnrolmentStore(keychain: keychain, folder: folder),
            owner: owner,
            consent: consent,
            keychain: keychain,
            ids: SystemIds.shared,
            clock: FixedClock(nowValueMs: OwnerModelAskTests.nowMs)
        )
    }

    private func comeBack(
        to address: AddressModel,
        from destination: AddressContext.Destination
    ) async throws -> GatewaySignIn.Confirming {
        try #require(address.startSignIn(destination: destination) != nil)
        guard case .started(let started) = address.signIn else { throw CocoaError(.featureUnsupported) }
        let shown = GatewaySignIn.Confirming(
            grant: try #require(GatewayGrant.find("g1." + String(repeating: "0", count: 64))),
            verifier: started.verifier,
            account: try #require(GatewayAccount.find("owner@example.com")),
            receivedAtMs: started.startedAtMs
        )
        KeychainSignInStore(keychain: keychain).save(.confirming(shown))
        await address.refresh()
        return shown
    }

    private func finishLink(_ address: AddressModel, _ consent: SharingConsent, restarts: Bool) async throws -> SharingConsent.Choice? {
        let consent = restarts ? SharingConsent(folder: temporary.folder) : consent
        let address = restarts ? buildAddress(consent) : address
        await KeychainEnrolmentStore(keychain: keychain, folder: temporary.folder).saveEnrolment(
            HostedEnrolment(control: "relay.example", id: "phone-1", secret: "s3cret", host: "abc.relay.example")
        )
        await address.refresh()
        #expect(address.signIn == .none)
        #expect(address.enrolmentHost == "abc.relay.example")
        return consent.choice
    }
}
