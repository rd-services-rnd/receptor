import Foundation

public struct FilesFetchInput: Sendable, Equatable {
    public static let outRoot = "out"
    public static let defaultFolder = outRoot + "/inbox"
    public static let toOption = "to"
    public static let usageMessage = "Use files fetch <link> [--to DIR]"
    public static let foreignLinkMessage = "Use a Receptor device link from this address."
    public static let foreignFolderMessage = "Choose a folder in this agent's home."
    private static let homePrefix = "~/"

    public let folder: String
    public let link: DeviceTransfer.Link

    public static func parse(_ call: IosCommandCall, origin: String?) throws -> FilesFetchInput {
        guard call.positionals.count == 1, call.args.listAll(toOption).count <= 1 else {
            throw UsageError(usageMessage)
        }
        let folder = try parseFolder(call.args.findOpt(toOption) ?? defaultFolder)
        guard let origin, let link = DeviceTransfer.Link.find(origin: origin, url: call.positionals[0]) else {
            throw UsageError(foreignLinkMessage)
        }
        return FilesFetchInput(folder: folder, link: link)
    }

    public func buildFilePath(name: String) -> String {
        folder + "/" + name
    }

    static func parseFolder(_ text: String) throws -> String {
        var trimmed = Substring(text.trimmingCharacters(in: .whitespaces))
        if trimmed.hasPrefix(homePrefix) {
            trimmed = trimmed.dropFirst(homePrefix.count)
        }
        let scalars = trimmed.unicodeScalars
        let parts = scalars.split(separator: "/").map(String.init).filter { $0 != "." }
        guard scalars.first != "/", !parts.contains("..") else {
            throw Reasons.fail(.failed, foreignFolderMessage)
        }
        let inOut = parts.first == outRoot ? parts : [outRoot] + parts
        return inOut.joined(separator: "/")
    }

    private init(folder: String, link: DeviceTransfer.Link) {
        self.folder = folder
        self.link = link
    }
}
