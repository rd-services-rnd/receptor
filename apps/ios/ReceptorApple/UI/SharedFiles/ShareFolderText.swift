enum ShareFolderText {
    static let title = "Share a folder?"
    static let agentsCanRead = "Agents you choose can read everything in it, including files added later."
    static let notOpened = "Receptor couldn’t open that. Choose another."
    static let notSharedWithAgent = "Not shared with an agent"
    static let nothingShared = "No folders shared yet"

    static func buildCanRead(_ agentName: String) -> String {
        "\(agentName) can read everything in it, including files added later."
    }
}
