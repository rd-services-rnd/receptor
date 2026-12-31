public enum SetupEndingText {
    public static func buildTitle(_ ending: SetupEnding, of request: SetupRequest, device: String) -> String {
        switch ending {
        case .ranOut where request.addsThisPhone: "The request to add this \(device) expired"
        case .ranOut: "The request from \(request.name) expired"
        case .refused where request.addsThisPhone, .notFinished where request.addsThisPhone: "This \(device) wasn’t added"
        case .refused: "\(request.name) wasn’t connected"
        case .wrongNumber: "That number didn’t match"
        case .notFinished: "\(request.name) didn’t finish connecting"
        }
    }

    public static func buildLine(of request: SetupRequest, startsHere: Bool) -> String {
        let next = startsHere || request.addsThisPhone ? "You can start again below." : "Start again in \(request.name)."
        return "Nothing was connected. \(next)"
    }
}
