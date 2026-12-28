public enum CameraStop: Error, Sendable, Equatable {
    case cancelled
    case leftApp
    case inUse
    case unavailable

    public func buildFailure() -> CommandFailure {
        switch self {
        case .cancelled:
            Reasons.fail(.declined, "Photo cancelled.")
        case .leftApp:
            Reasons.fail(.declined, "Photo cancelled.", hint: "Receptor has to stay open on the phone until the photo is taken.")
        case .inUse:
            Reasons.fail(.busy, "The camera is in use.", hint: "Try again in a moment.")
        case .unavailable:
            Reasons.fail(.unavailable, "Camera unavailable. Try the other lens.")
        }
    }
}
