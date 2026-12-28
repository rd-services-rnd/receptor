import Foundation
import ReceptorCore
import ReceptorProtocol

struct ShortcutsProvider: CapabilityProvider {
    static let runBase = "shortcuts://run-shortcut"
    static let handoffText = "opened in Shortcuts"
    static let resultText = "not reported"
    private static let unreserved = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~")

    let shortcuts: any ShortcutList
    let opener: any ShortcutOpener
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.shortcutsList, .shortcutsRun]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let shared = shortcuts.list().filter { $0.isShared(with: caller.connectionId) }
            switch call.command {
            case .shortcutsRun:
                return try await runShortcut(call.positionals[0], input: call.args.findOpt("input"), shared: shared, printer: printer)
            default:
                let records = shared.map { CommandRecord(["name": .string($0.name)]) }
                return try printer.emitList(records, environment: environment)
            }
        }
    }

    private func runShortcut(_ name: String, input: String?, shared: [OwnerShortcut], printer: CommandPrinter) async throws -> CommandOutcome {
        guard shared.contains(where: { $0.name == name }) else {
            throw Reasons.fail(
                .notFound,
                "\(AppCommandRunner.ownerName) hasn't shared a shortcut named \(name).",
                hint: "See the shared ones with receptor shortcuts list."
            )
        }
        guard let url = Self.buildRunUrl(name: name, input: input) else {
            throw Reasons.fail(.failed, "Couldn't build a Shortcuts link for \(name).")
        }
        switch await opener.openIfForeground(url) {
        case .opened:
            return printer.emit(CommandRecord([
                "shortcut": .string(name),
                "handoff": .string(Self.handoffText),
                "result": .string(Self.resultText),
            ]))
        case .notForeground:
            throw Reasons.fail(
                .unavailable,
                "Receptor isn't on screen, so it can't open Shortcuts.",
                hint: "Shortcuts run only while Receptor is open on the phone."
            )
        case .refused:
            throw Reasons.fail(.failed, "iOS didn't open Shortcuts.")
        }
    }

    static func buildRunUrl(name: String, input: String?) -> URL? {
        var text = "\(runBase)?name=\(encode(name))"
        if let input {
            text += "&input=text&text=\(encode(input))"
        }
        return URL(string: text)
    }

    private static func encode(_ value: String) -> String {
        value.addingPercentEncoding(withAllowedCharacters: unreserved) ?? ""
    }
}
