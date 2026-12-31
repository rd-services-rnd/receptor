public enum SetupEndingPlace: Equatable, Sendable {
    case phoneChoice
    case steps(startsHere: Bool)
    case approval
}

public enum SetupEndingText {
    public static func buildTitle(
        _ ending: SetupEnding, of request: SetupRequest, device: String, at place: SetupEndingPlace
    ) -> String {
        let isAboutThisPhone = request.addsThisPhone || place == .phoneChoice
        return switch ending {
        case .ranOut where isAboutThisPhone: "The request to add this \(device) expired"
        case .ranOut: "The request from \(request.name) expired"
        case .refused where isAboutThisPhone, .notFinished where isAboutThisPhone: "This \(device) wasn’t added"
        case .refused: "\(request.name) wasn’t connected"
        case .wrongNumber: "That number didn’t match"
        case .notFinished: "\(request.name) didn’t finish connecting"
        }
    }

    public static func buildLine(of request: SetupRequest, at place: SetupEndingPlace) -> String? {
        switch place {
        case .phoneChoice: "Choose again below."
        case .steps(let startsHere) where startsHere || request.addsThisPhone: "You can start again below."
        case .steps: "Start again in \(request.name)."
        case .approval: request.addsThisPhone ? nil : "Nothing was connected. Start again in \(request.name)."
        }
    }
}
