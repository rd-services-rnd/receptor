enum ClaudeCodeCommand {
    private static let serverName = "phone"

    static let signInStep = "Then open Claude Code, run /mcp and choose \(serverName) to sign in."
    static let reconnectStep = "In Claude Code, run /mcp and choose \(serverName) to sign in again."

    static func buildAddServer(address: String) -> String {
        "claude mcp add --transport http \(serverName) --scope user \(address)"
    }
}
