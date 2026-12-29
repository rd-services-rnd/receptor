public struct WelcomeChoices: Sendable, Equatable {
    public var abilities: Set<IosAbility> = [] {
        didSet {
            if abilities.contains(.health) != oldValue.contains(.health) {
                healthConsent = nil
            }
        }
    }
    public private(set) var healthConsent: HealthConsent?

    public init() {}

    public mutating func agreeToHealth(atMs: Int64) {
        abilities.insert(.health)
        healthConsent = HealthConsent(atMs: atMs)
    }

    public func findNextStep(after step: WelcomeStep) -> WelcomeStep? {
        WelcomeStep.allCases.drop { $0 != step }.dropFirst().first(where: isNeeded)
    }

    private func isNeeded(_ step: WelcomeStep) -> Bool {
        switch step {
        case .abilities: true
        case .folder: abilities.contains(.files)
        case .health: abilities.contains(.health)
        case .review: !abilities.isEmpty
        }
    }
}
