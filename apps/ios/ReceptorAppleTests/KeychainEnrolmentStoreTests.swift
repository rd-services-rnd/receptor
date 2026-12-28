import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@Suite(.serialized) struct KeychainEnrolmentStoreTests {
    private let enrolment = HostedEnrolment(control: "relay.example", id: "phone-1", secret: "s3cret", host: "abc.relay.example")

    @Test func enrolmentRoundTripsAndClears() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let keychain = KeychainStore(service: "app.receptor.ios.tests.\(UUID().uuidString)")
        let store = KeychainEnrolmentStore(keychain: keychain, folder: temporary.folder)

        #expect(await store.findEnrolment() == nil)
        await store.saveEnrolment(enrolment)
        #expect(await KeychainEnrolmentStore(keychain: keychain, folder: temporary.folder).findEnrolment() == enrolment)

        await store.saveEnrolment(nil)
        #expect(await store.findEnrolment() == nil)
    }

    @Test func forgettingKeepsTheGiveUpReportInTheFolder() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let keychain = KeychainStore(service: "app.receptor.ios.tests.\(UUID().uuidString)")
        let store = KeychainEnrolmentStore(keychain: keychain, folder: temporary.folder)
        let report = HostedGiveUpReport(atMs: 1_234, request: "abcdefghijklmnopqrstuv", result: .done)
        await store.saveEnrolment(enrolment)

        await store.forgetEnrolment(report: report)

        let reloaded = KeychainEnrolmentStore(keychain: keychain, folder: temporary.folder)
        #expect(await reloaded.findEnrolment() == nil)
        #expect(await reloaded.findGiveUp() == report)
        await reloaded.deleteGiveUp()
        #expect(await store.findGiveUp() == nil)
        await reloaded.deleteGiveUp()
    }

    @Test func giveUpWithoutRequestRoundTrips() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let store = KeychainEnrolmentStore(
            keychain: KeychainStore(service: "app.receptor.ios.tests.\(UUID().uuidString)"),
            folder: temporary.folder
        )
        let report = HostedGiveUpReport(atMs: 99, request: nil, result: .failed)

        await store.saveGiveUp(report)

        #expect(await store.findGiveUp() == report)
    }
}
