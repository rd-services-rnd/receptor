import Foundation

public struct ExecInput: Sendable, Equatable {
    public static let defaultTimeoutSeconds = 120
    public static let maxTimeoutSeconds = 3600

    public let cmd: String
    public let timeoutSeconds: Int
    public let cwd: String?
    public let isBackground: Bool

    private init(
        cmd: String,
        timeoutSeconds: Int,
        cwd: String?,
        isBackground: Bool
    ) {
        self.cmd = cmd
        self.timeoutSeconds = timeoutSeconds
        self.cwd = cwd
        self.isBackground = isBackground
    }

    public static func parse(_ args: [String: JsonValue]) throws -> ExecInput {
        guard let cmd = args.findNonBlankText("cmd") else {
            throw ToolInputError("cmd is required")
        }
        let rawTimeout = args["timeout_s"]?.toIntLossy() ?? defaultTimeoutSeconds
        let clampedTimeout = min(max(rawTimeout, 1), maxTimeoutSeconds)
        return ExecInput(
            cmd: cmd,
            timeoutSeconds: clampedTimeout,
            cwd: args.findText("cwd"),
            isBackground: args["background"]?.toBoolStrict() == true
        )
    }
}
