import Foundation
import ReceptorProtocol

public protocol RemoteSeqStore: Sendable {
    func findStoredSeq() -> String?
    func saveStoredSeq(_ stored: String) throws
}

public actor RemoteNarrowings {
    public static let seqNotSavedEvent = "Remote narrowing refused: sequence not saved"

    private let key: RelayNarrowKey
    private let seqStore: any RemoteSeqStore
    private let apply: @Sendable (RemoteNarrowing) async -> NarrowingResult
    private let recordFailure: FailureRecorder

    public init(
        key: RelayNarrowKey,
        seqStore: any RemoteSeqStore,
        apply: @escaping @Sendable (RemoteNarrowing) async -> NarrowingResult,
        recordFailure: @escaping FailureRecorder
    ) {
        self.key = key
        self.seqStore = seqStore
        self.apply = apply
        self.recordFailure = recordFailure
    }

    public func verifyAndApply(phoneId: RelayPhoneId, signed: SignedNarrowing) async -> NarrowingResult {
        let lastApplied = StoredRemoteSeq.parse(seqStore.findStoredSeq(), recordInputFailure: recordFailure)
        switch RemoteNarrowingCheck.check(signed: signed, phoneId: phoneId, key: key, lastApplied: lastApplied) {
        case .refuse(let refusal):
            recordFailure(refusal.logEvent)
            return .refused
        case .apply(let seq, let narrowing):
            do {
                try seqStore.saveStoredSeq(StoredRemoteSeq.toStored(seq))
            } catch {
                recordFailure(Self.seqNotSavedEvent)
                return .refused
            }
            return await apply(narrowing)
        }
    }
}
