import Foundation
import Testing
@testable import Receptor

@Suite(.serialized) struct KeychainStoreTests {
    private let keychain = KeychainStore(service: "app.receptor.ios.tests.\(UUID().uuidString)")

    @Test func saveFindAndDelete() throws {
        #expect(try keychain.find(.hostedEnrolment) == nil)

        try keychain.save(Data("first".utf8), for: .hostedEnrolment)
        #expect(try keychain.find(.hostedEnrolment) == Data("first".utf8))

        try keychain.save(Data("second".utf8), for: .hostedEnrolment)
        #expect(try keychain.find(.hostedEnrolment) == Data("second".utf8))

        try keychain.delete(.hostedEnrolment)
        #expect(try keychain.find(.hostedEnrolment) == nil)
        try keychain.delete(.hostedEnrolment)
    }

    @Test func servicesDoNotShareItems() throws {
        let other = KeychainStore(service: "app.receptor.ios.tests.\(UUID().uuidString)")
        defer {
            deleteRecordingIssue(keychain)
            deleteRecordingIssue(other)
        }
        try keychain.save(Data("mine".utf8), for: .hostedEnrolment)

        #expect(try other.find(.hostedEnrolment) == nil)
    }

    private func deleteRecordingIssue(_ store: KeychainStore) {
        do {
            try store.delete(.hostedEnrolment)
        } catch {
            Issue.record(error)
        }
    }
}
