import Foundation
import ReceptorCore

enum PhotoOwnerSwitchOutcome: Sendable, Equatable {
    case applied(PhotoSwitchResult)
    case notProven(BiometricOutcome)
    case saveFailed
}

enum PhotoOwnerClearOutcome: Sendable, Equatable {
    case applied(PhotoClearResult)
    case saveFailed
}

struct PhotoSearchOwnerActions: Sendable {
    let index: PhotoSearchIndex
    let audit: AuditLog
    let biometric: any BiometricAsking
    let onWorkNeeded: @Sendable () -> Void

    init(
        index: PhotoSearchIndex, audit: AuditLog, biometric: any BiometricAsking = BiometricGate(),
        onWorkNeeded: @escaping @Sendable () -> Void = {}
    ) {
        self.index = index
        self.audit = audit
        self.biometric = biometric
        self.onWorkNeeded = onWorkNeeded
    }

    func setSwitch(_ switchKind: PhotoSearchSwitch, isOn: Bool) async -> PhotoOwnerSwitchOutcome {
        if isOn {
            let outcome = await biometric.ask(reason: switchKind.biometricReason)
            guard outcome == .approved else { return .notProven(outcome) }
        }
        do {
            let result = try await index.setSwitch(switchKind, isOn: isOn)
            let action = isOn ? OwnerAuditAction.photosSearchOn.key : OwnerAuditAction.photosSearchOff.key
            audit.record(actor: OwnerAuditAction.ownerActor, action: action, detail: switchKind.auditName)
            if isOn { onWorkNeeded() }
            return .applied(result)
        } catch {
            PhotoSearchLog.record(.settingsSaveFailed)
            return .saveFailed
        }
    }

    func clearIndex() async -> PhotoOwnerClearOutcome {
        do {
            let result = try await index.clearAll()
            let bytes = result.clearedBytes
            let detail = bytes > 0 ? ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file) : ""
            audit.record(actor: OwnerAuditAction.ownerActor, action: OwnerAuditAction.photosIndexClear.key, detail: detail)
            if await index.readSettings().isAnyOn { onWorkNeeded() }
            return .applied(result)
        } catch {
            PhotoSearchLog.record(.settingsSaveFailed)
            return .saveFailed
        }
    }
}
