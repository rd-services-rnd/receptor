import Foundation

public actor ReplyCredit {
    private var allowanceBytes: Int64
    private var waiters: [UInt64: CheckedContinuation<Void, any Error>] = [:]
    private var blockedSenderObservers: [CheckedContinuation<Void, Never>] = []
    private var nextWaiterID: UInt64 = 0

    public init(windowBytes: Int64 = GatewayReply.replyWindowBytes) {
        self.allowanceBytes = windowBytes
    }

    public var currentAllowanceBytes: Int64 {
        allowanceBytes
    }

    var waiterCount: Int {
        waiters.count
    }

    func waitForBlockedSender() async {
        guard waiters.isEmpty else { return }
        await withCheckedContinuation { blockedSenderObservers.append($0) }
    }

    public func grant(_ bytes: Int64) {
        allowanceBytes += bytes
        if allowanceBytes > 0 && !waiters.isEmpty {
            let pending = Array(waiters.values)
            waiters.removeAll()
            for continuation in pending {
                continuation.resume()
            }
        }
    }

    public func take(_ bytes: Int64) async throws {
        while allowanceBytes <= 0 {
            try Task.checkCancellation()
            let waiterID = nextWaiterID
            nextWaiterID &+= 1
            try await withTaskCancellationHandler {
                try await waitForPositiveAllowance(id: waiterID)
            } onCancel: {
                Task {
                    await self.cancelWaiter(id: waiterID)
                }
            }
        }
        allowanceBytes -= bytes
    }

    public func takeText(_ text: String) async throws {
        try await take(GatewayBody.countUtf8Bytes(text))
    }

    private func waitForPositiveAllowance(id: UInt64) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, any Error>) in
            if Task.isCancelled {
                continuation.resume(throwing: CancellationError())
                return
            }
            if allowanceBytes > 0 {
                continuation.resume(returning: ())
                return
            }
            waiters[id] = continuation
            for observer in blockedSenderObservers { observer.resume() }
            blockedSenderObservers.removeAll()
        }
    }

    private func cancelWaiter(id: UInt64) {
        if let continuation = waiters.removeValue(forKey: id) {
            continuation.resume(throwing: CancellationError())
        }
    }
}
