public enum CallAudit {
    public static func buildLine(_ call: IosCommandCall, line: String) -> String {
        switch call.command {
        case .camPhoto, .notifPost, .batch: "\(IosCommand.linePrefix) \(call.command.name)"
        default: HealthAuditLine.build(call, line: line)
        }
    }

    public static func buildDetail(_ call: IosCommandCall, line: String) -> String {
        switch call.command.auditAction {
        case .cmd: buildLine(call, line: line)
        case .camPhoto: CameraLens.find(call)?.key ?? ""
        default: ""
        }
    }
}
