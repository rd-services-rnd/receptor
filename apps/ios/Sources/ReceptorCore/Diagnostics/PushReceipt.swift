public struct PushReceipt: Codable, Sendable, Equatable {
    static let launchWindowMs: Int64 = 10_000

    public let pushKind: PushWakeOpenWireNames.ProvisionalWakeKind?
    public let pushDelayMs: Int64?
    public let isCharging: Bool?
    public let batteryPercent: Int?
    public let isLowPowerOn: Bool?
    public let backgroundRefresh: BackgroundRefresh?
    public let wakeId: ConnectionEvent.RequestId?
    public let sentAtMs: Int64?
    public let isProtectedDataAvailable: Bool?
    public let wasAppRunning: Bool?
    public let areLiveActivitiesOn: Bool?

    public init(
        pushKind: PushWakeOpenWireNames.ProvisionalWakeKind?,
        pushDelayMs: Int64?,
        isCharging: Bool?,
        batteryPercent: Int?,
        isLowPowerOn: Bool?,
        backgroundRefresh: BackgroundRefresh?,
        wakeId: ConnectionEvent.RequestId? = nil,
        sentAtMs: Int64? = nil,
        isProtectedDataAvailable: Bool? = nil,
        wasAppRunning: Bool? = nil,
        areLiveActivitiesOn: Bool? = nil
    ) {
        self.pushKind = pushKind
        self.pushDelayMs = pushDelayMs
        self.isCharging = isCharging
        self.batteryPercent = batteryPercent
        self.isLowPowerOn = isLowPowerOn
        self.backgroundRefresh = backgroundRefresh
        self.wakeId = wakeId
        self.sentAtMs = sentAtMs
        self.isProtectedDataAvailable = isProtectedDataAvailable
        self.wasAppRunning = wasAppRunning
        self.areLiveActivitiesOn = areLiveActivitiesOn
    }

    var isEmpty: Bool {
        self == PushReceipt(
            pushKind: nil, pushDelayMs: nil, isCharging: nil, batteryPercent: nil, isLowPowerOn: nil, backgroundRefresh: nil
        )
    }

    public static func delayMs(sentAtMs: Int64?, receivedAtMs: Int64) -> Int64? {
        sentAtMs.map { receivedAtMs - $0 }
    }

    public static func wasAppRunning(launchedAgoMs: Int64) -> Bool {
        launchedAgoMs > launchWindowMs
    }

    public static func roundBatteryPercent(_ level: Float) -> Int? {
        (0...1).contains(level) ? Int((level * 10).rounded()) * 10 : nil
    }
}
