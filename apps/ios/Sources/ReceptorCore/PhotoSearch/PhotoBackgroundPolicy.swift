public enum PhotoBackgroundRunOutcome: Sendable, Equatable {
    case complete
    case waitingOnCloudOrPreview
    case workRemaining
}

public enum PhotoBackgroundSchedule {
    public static let soonDelaySeconds = 15 * 60
    public static let laterDelaySeconds = 6 * 60 * 60

    public static func findDelaySeconds(
        isAnySwitchOn: Bool, outcome: PhotoBackgroundRunOutcome, hasPendingDeletion: Bool = false
    ) -> Int? {
        if hasPendingDeletion { return soonDelaySeconds }
        guard isAnySwitchOn else { return nil }
        switch outcome {
        case .workRemaining: return soonDelaySeconds
        case .complete, .waitingOnCloudOrPreview: return laterDelaySeconds
        }
    }
}

public enum PhotoComputeDeviceKind: Sendable, Equatable, Hashable {
    case neuralEngine, cpu, gpu
}

public enum PhotoComputeChoice {
    public static func findBackgroundDevice(
        in available: [PhotoComputeDeviceKind], allowNeuralEngine: Bool = true
    ) -> PhotoComputeDeviceKind? {
        if allowNeuralEngine, available.contains(.neuralEngine) { return .neuralEngine }
        return available.contains(.cpu) ? .cpu : nil
    }
}
