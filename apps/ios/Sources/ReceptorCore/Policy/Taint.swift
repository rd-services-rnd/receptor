import Foundation

public enum Taint: Sendable, Equatable, Hashable {
    case read(what: String, atMs: Int64)
    case otherDevice(DeviceSet.Handle)
    case viewedFile
    case ownProgram
    case runningJob
    case beforeRestart

    public var isLocalRead: Bool {
        if case .otherDevice = self {
            return false
        }
        return true
    }

    public func buildWarning(clientName: String) -> String {
        switch self {
        case .read(let what, _):
            "\(clientName) recently read \(what)"
        case .otherDevice(let source):
            "\(clientName) recently read content from others on \(source.value)"
        case .viewedFile:
            "\(clientName) has just opened a file that may hold content from others"
        case .ownProgram:
            "\(clientName) may have read content from others with its own program"
        case .runningJob:
            "\(clientName) may be reading content from others with a program it left running"
        case .beforeRestart:
            "\(clientName) may have read content from others before Receptor restarted"
        }
    }
}
