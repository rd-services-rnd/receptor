enum SignInEndedText {
    static let mismatchTitle = "That number didn’t match"
    static let endedTitle = "This sign-in has ended"
    static let nothingConnected = "Nothing was connected."
    static let nothingShared = "Nothing was shared."

    static func buildDeclinedTitle(_ name: String) -> String {
        "\(name) wasn’t connected"
    }

    static func buildMismatchLine(canTryAgain: Bool) -> String {
        canTryAgain ? "\(nothingConnected) Start again to get a new number." : nothingConnected
    }
}
