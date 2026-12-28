import Foundation
import ReceptorCore

struct KeychainEnrolmentStore: GatewayEnrolmentStore {
    private let keychain: KeychainStore
    private let giveUpUrl: URL

    init(keychain: KeychainStore = KeychainStore(), folder: StorageFolder) {
        self.keychain = keychain
        giveUpUrl = folder.fileUrl(.hostedGiveUp)
    }

    func findEnrolment() async -> HostedEnrolment? {
        readEnrolment()
    }

    func readEnrolment() -> HostedEnrolment? {
        let data: Data?
        do {
            data = try keychain.find(.hostedEnrolment)
        } catch let error as KeychainError {
            AppLog.record(.keychainReadFailed, code: Int(error.status))
            return nil
        } catch {
            AppLog.record(.keychainReadFailed)
            return nil
        }
        guard let data else {
            return nil
        }
        do {
            return try JSONDecoder().decode(HostedEnrolment.self, from: data)
        } catch {
            AppLog.record(.storedEnrolmentUnreadable)
            return nil
        }
    }

    func saveEnrolment(_ enrolment: HostedEnrolment?) async {
        guard let enrolment else {
            deleteStoredEnrolment()
            return
        }
        let data: Data
        do {
            data = try JSONEncoder().encode(enrolment)
        } catch {
            AppLog.record(.storedEnrolmentUnwritable)
            return
        }
        do {
            try keychain.save(data, for: .hostedEnrolment)
        } catch let error as KeychainError {
            AppLog.record(.keychainWriteFailed, code: Int(error.status))
        } catch {
            AppLog.record(.keychainWriteFailed)
        }
    }

    func findGiveUp() async -> HostedGiveUpReport? {
        guard FileManager.default.fileExists(atPath: giveUpUrl.path(percentEncoded: false)) else {
            return nil
        }
        let text: String
        do {
            text = try String(contentsOf: giveUpUrl, encoding: .utf8)
        } catch {
            AppLog.record(.giveUpReadFailed)
            return nil
        }
        guard let report = HostedGiveUpReport.parseStored(text) else {
            AppLog.record(.giveUpUnreadable)
            return nil
        }
        return report
    }

    func forgetEnrolment(report: HostedGiveUpReport) async {
        deleteStoredEnrolment()
        await saveGiveUp(report)
    }

    func saveGiveUp(_ report: HostedGiveUpReport) async {
        do {
            try Data(report.toStored().utf8).write(
                to: giveUpUrl,
                options: [.atomic, StorageNames.dataWriteProtection]
            )
        } catch {
            AppLog.record(.giveUpWriteFailed)
        }
    }

    func deleteGiveUp() async {
        guard FileManager.default.fileExists(atPath: giveUpUrl.path(percentEncoded: false)) else {
            return
        }
        do {
            try FileManager.default.removeItem(at: giveUpUrl)
        } catch {
            AppLog.record(.giveUpDeleteFailed)
        }
    }

    private func deleteStoredEnrolment() {
        do {
            try keychain.delete(.hostedEnrolment)
        } catch let error as KeychainError {
            AppLog.record(.keychainDeleteFailed, code: Int(error.status))
        } catch {
            AppLog.record(.keychainDeleteFailed)
        }
    }
}
