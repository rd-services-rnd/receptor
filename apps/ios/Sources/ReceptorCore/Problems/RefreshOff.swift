extension ProblemFacts {
    public func shouldShowRefreshOff(canTell: Bool) -> Bool {
        canTell && link.canWake && !isLowPowerOn && backgroundRefresh == .off
    }
}

extension LinkReading {
    fileprivate var canWake: Bool {
        switch self {
        case .linked, .unknown: true
        case .notLinked, .noAddress: false
        }
    }
}
