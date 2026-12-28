public struct DoctorFacts: Sendable, Equatable {
    public let device: DoctorDevice
    public let link: LinkReading
    public let backgroundRefresh: BackgroundRefresh
    public let isLowPowerOn: Bool
    public let notifications: IosAccess
    public let canApprove: Bool
    public let accessOff: [IosAbility]
    public let isActivityIntact: Bool

    public init(
        device: DoctorDevice,
        link: LinkReading,
        backgroundRefresh: BackgroundRefresh,
        isLowPowerOn: Bool,
        notifications: IosAccess,
        canApprove: Bool,
        accessOff: [IosAbility],
        isActivityIntact: Bool
    ) {
        self.device = device
        self.link = link
        self.backgroundRefresh = backgroundRefresh
        self.isLowPowerOn = isLowPowerOn
        self.notifications = notifications
        self.canApprove = canApprove
        self.accessOff = accessOff
        self.isActivityIntact = isActivityIntact
    }
}

public struct DoctorDevice: Sendable, Equatable {
    public let model: String
    public let noun: String
    public let system: String
    public let systemVersion: String
    public let receptorVersion: String

    public init(model: String, noun: String, system: String, systemVersion: String, receptorVersion: String) {
        self.model = model
        self.noun = noun
        self.system = system
        self.systemVersion = systemVersion
        self.receptorVersion = receptorVersion
    }
}

public enum BackgroundRefresh: String, Codable, Sendable, Equatable, CaseIterable {
    case on
    case off
    case restricted
}
