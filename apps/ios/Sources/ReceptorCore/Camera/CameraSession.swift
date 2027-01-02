import Foundation

public struct CameraSession: Sendable {
    public struct Photo: Sendable, Equatable {
        public let id = UUID()
        public let sizeBytes: Int
        public let digest: Data

        public init(sizeBytes: Int, digest: Data) {
            self.sizeBytes = sizeBytes
            self.digest = digest
        }
    }

    public struct Ticket: Sendable, Equatable {
        public let connectionId: String
        public let id: UUID
        public let needsApproval: Bool
    }

    public static let idleLimit: Duration = .seconds(300)
    public private(set) var connectionId: String?
    public private(set) var count = 0
    private var pending: Ticket?
    private var expires: ContinuousClock.Instant?
    private var started = false
    private var photos: [String: Photo] = [:]

    public init() {}

    public func isExpired(at now: ContinuousClock.Instant) -> Bool {
        expires.map { now >= $0 } ?? false
    }

    public mutating func reserve(for agent: String, at now: ContinuousClock.Instant) -> Ticket? {
        guard pending == nil, !isExpired(at: now), connectionId == nil || connectionId == agent else { return nil }
        let ticket = Ticket(connectionId: agent, id: UUID(), needsApproval: connectionId == nil)
        pending = ticket
        connectionId = agent
        return ticket
    }

    public mutating func start(_ ticket: Ticket, at now: ContinuousClock.Instant) -> Bool {
        guard pending == ticket, !started, !isExpired(at: now) else { return false }
        started = true
        if expires == nil { expires = now + Self.idleLimit }
        return true
    }

    public func allows(_ ticket: Ticket, at now: ContinuousClock.Instant) -> Bool {
        started && pending == ticket && !isExpired(at: now)
    }

    public mutating func record(_ ticket: Ticket, path: String, photo: Photo, at now: ContinuousClock.Instant) {
        guard allows(ticket, at: now) else { return }
        photos[path] = photo
        count += 1
        expires = now + Self.idleLimit
        pending = nil
        started = false
    }

    public func findPhoto(for agent: String, path: String, at now: ContinuousClock.Instant) -> Photo? {
        guard connectionId == agent, !isExpired(at: now) else { return nil }
        return photos[path]
    }

    public func isPending(_ ticket: Ticket) -> Bool {
        pending == ticket
    }

    public mutating func end() {
        self = CameraSession()
    }
}

extension OwnerState {
    public func allowsCameraSession(for id: String) -> Bool {
        guard let agent = findAgent(id), !isPaused(connectionId: id) else { return false }
        return agent.record.settings.canAct && agent.abilities.contains(.camera) && usableDeviceAbilities.contains(.camera)
    }
}
