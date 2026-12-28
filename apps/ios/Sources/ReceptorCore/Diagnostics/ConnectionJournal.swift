import Foundation

public actor ConnectionJournal {
    private static let retryMs: Int64 = 60_000
    private let clock: any Clock
    private let load: @Sendable () -> [ConnectionEvent]?
    private let appendLine: @Sendable (ConnectionEvent) -> Bool
    private let save: @Sendable ([ConnectionEvent]) -> Bool
    private var history = ConnectionHistory()
    private var clearedAt: ContinuousClock.Instant?
    private var loaded = false
    private var dirty = false
    private var flushTask: Task<Void, Never>?
    private var expiryTask: Task<Void, Never>?
    private var scheduledMs: Int64?

    public init(
        clock: any Clock,
        load: @escaping @Sendable () -> [ConnectionEvent]?,
        append: @escaping @Sendable (ConnectionEvent) -> Bool,
        save: @escaping @Sendable ([ConnectionEvent]) -> Bool
    ) {
        self.clock = clock
        self.load = load
        self.appendLine = append
        self.save = save
    }

    deinit {
        flushTask?.cancel()
        expiryTask?.cancel()
    }

    public enum ClearResult: Sendable, Equatable {
        case cleared, notApproved, writeFailed
    }

    public func clear(askOwner: @Sendable () async -> Bool) async -> ClearResult {
        guard await askOwner(), !Task.isCancelled else { return .notApproved }
        let cutoff = ContinuousClock.now
        guard save([]) else { return .writeFailed }
        clearedAt = cutoff
        loaded = true
        history.clear()
        dirty = false
        flushTask?.cancel()
        flushTask = nil
        expiryTask?.cancel()
        expiryTask = nil
        scheduledMs = nil
        return .cleared
    }

    public func append(_ entry: ConnectionEvent, queuedAt: ContinuousClock.Instant = .now) {
        if let clearedAt, queuedAt <= clearedAt { return }
        let now = clock.nowMs()
        guard refresh(nowMs: now) else { return }
        let count = history.rows.count
        let accepted = history.append(entry, nowMs: now)
        scheduleExpiry()
        if dirty || history.rows.count < count {
            flush()
        } else if accepted && !appendLine(entry) {
            dirty = true
            scheduleFlush(afterMs: Self.retryMs)
        }
    }

    public func snapshot() -> [ConnectionEvent] {
        listRows().map(\.event)
    }

    public func listRows() -> [HistoryRow] {
        guard refresh(nowMs: clock.nowMs()) else { return history.rows }
        scheduleExpiry()
        if dirty { flush() }
        return history.rows
    }

    private func refresh(nowMs now: Int64) -> Bool {
        if !loaded {
            guard let stored = load() else { return false }
            loaded = true
            history.update(stored, nowMs: now)
            dirty = stored.count != history.rows.count
            return true
        }
        let count = history.rows.count
        history.update([], nowMs: now)
        if count != history.rows.count { dirty = true }
        return true
    }

    private func scheduleExpiry() {
        let next = history.nextExpiryMs
        guard scheduledMs != next else { return }
        scheduledMs = next
        expiryTask?.cancel()
        guard let next else { return }
        let delay = max(0, next - clock.nowMs())
        expiryTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(delay))
            guard !Task.isCancelled else { return }
            await self?.expire()
        }
    }

    private func expire() {
        scheduledMs = nil
        _ = snapshot()
    }

    private func scheduleFlush(afterMs delay: Int64) {
        guard flushTask == nil else { return }
        flushTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(delay))
            guard !Task.isCancelled else { return }
            await self?.flush()
        }
    }

    private func flush() {
        flushTask?.cancel()
        flushTask = nil
        dirty = !save(history.entries)
        if dirty { scheduleFlush(afterMs: Self.retryMs) }
    }
}
