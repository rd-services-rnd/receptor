import Foundation
import ReceptorCore

struct AppFileRoots: OutputFiles {
    static let outOnlyMessage = "--out writes only under out/"

    let urls: [AppFileRoot: URL]
    let shared: SharedFiles?
    let healthFiles: HealthFiles?
    private let connectionId: String?

    init(urls: [AppFileRoot: URL], shared: SharedFiles? = nil) {
        self.init(urls: urls, shared: shared, healthFiles: urls[.out].map(HealthFiles.init), connectionId: nil)
    }

    private init(urls: [AppFileRoot: URL], shared: SharedFiles?, healthFiles: HealthFiles?, connectionId: String?) {
        self.urls = urls
        self.shared = shared
        self.healthFiles = healthFiles
        self.connectionId = connectionId
    }

    static func buildDefault(shared: SharedFiles) -> AppFileRoots {
        AppFileRoots(urls: buildDefaultUrls(), shared: shared)
    }

    static func buildOutput() -> AppFileRoots {
        AppFileRoots(urls: buildDefaultUrls())
    }

    private static func buildDefaultUrls() -> [AppFileRoot: URL] {
        let urls = AppFileRoot.allCases.compactMap { root in root.findDefaultUrl().map { (root, $0) } }
        return Dictionary(uniqueKeysWithValues: urls)
    }

    static func findRoot(_ path: String) -> AppFileRoot? {
        parseParts(path)?.first.flatMap(AppFileRoot.init(rawValue:))
    }

    static func findAbility(_ path: String) -> IosAbility? {
        guard findRoot(path) == .out else {
            return .files
        }
        return parseParts(path)?.dropFirst().first?.lowercased() == HealthFiles.folderName ? .health : nil
    }

    func scoped(to connectionId: String) throws -> any OutputFiles {
        try scopedRoots(to: connectionId)
    }

    func scopedRoots(to connectionId: String) throws -> AppFileRoots {
        guard let outUrl = urls[.out], Self.isAgentFolderName(connectionId) else {
            throw Reasons.fail(.failed, "Receptor couldn't find this agent's out/ folder.")
        }
        var scoped = urls
        scoped[.out] = outUrl.appending(path: connectionId, directoryHint: .isDirectory)
        return AppFileRoots(urls: scoped, shared: shared, healthFiles: healthFiles, connectionId: connectionId)
    }

    func getLocation(_ path: String) throws -> AppFileLocation {
        let location = try openLocation(path)
        guard location.isRoot || CloudFiles.exists(location.url) else {
            location.endAccess()
            throw Reasons.fail(.notFound, "No such file: \(location.agentPath)")
        }
        return location
    }

    func listSharedItems() -> [SharedItem] {
        connectionId.flatMap { shared?.listItems(connectionId: $0) } ?? []
    }

    func findChild(_ name: String, of folder: AppFileLocation) -> AppFileLocation? {
        let agentPath = folder.agentPath + "/" + name
        guard let access = folder.access else {
            return findLocation(agentPath)
        }
        let url = folder.url.appending(path: name)
        guard Self.isInside(url, root: access.url) else {
            return nil
        }
        return AppFileLocation(root: folder.root, url: url, agentPath: agentPath)
    }

    static func isSharedRoot(_ path: String) -> Bool {
        parseParts(path) == [AppFileRoot.shared.name]
    }

    func openLocation(_ path: String) throws -> AppFileLocation {
        guard !Self.isSharedRoot(path) else {
            throw FileReachText.buildFolder(AppFileRoot.shared.name)
        }
        guard let parts = Self.parseParts(path), parts.first == AppFileRoot.shared.name else {
            guard let location = findLocation(path) else {
                throw FileReachText.buildOutOfReach(path)
            }
            return location
        }
        guard let shared, let connectionId else {
            throw FileReachText.buildOutOfReach(path)
        }
        let access = try shared.openItem(named: parts[1], connectionId: connectionId)
        let url = parts.dropFirst(2).reduce(access.url) { $0.appending(path: $1) }
        guard Self.isInside(url, root: access.url) else {
            access.end()
            throw FileReachText.buildOutOfReach(path)
        }
        return AppFileLocation(root: .shared, url: url, agentPath: parts.joined(separator: "/"), access: access)
    }

    func getPlace(_ url: URL, of location: AppFileLocation) throws -> FilePlace {
        let rootPath = location.root == .shared
            ? location.agentPath.split(separator: "/").prefix(2).joined(separator: "/")
            : location.root.name
        guard let root = location.access?.url ?? urls[location.root],
              let place = try FilePlace.find(url, in: root, rootPath: rootPath) else {
            throw FileReachText.buildOutOfReach(location.agentPath)
        }
        return place
    }

    func findLocation(_ path: String) -> AppFileLocation? {
        guard let parts = Self.parseParts(path), let first = parts.first,
              let root = AppFileRoot(rawValue: first), let rootUrl = urls[root] else {
            return nil
        }
        let rest = Array(parts.dropFirst())
        let url = rest.reduce(rootUrl) { $0.appending(path: $1) }
        guard Self.isInside(url, root: rootUrl) else {
            return nil
        }
        return AppFileLocation(root: root, url: url, agentPath: parts.joined(separator: "/"))
    }

    func requireWritable(_ path: String) throws {
        _ = try findOutLocation(path)
    }

    func write(_ data: Data, to path: String) throws -> String {
        let location = try createOutLocation(path)
        try data.write(to: location.url, options: .atomic)
        return location.agentPath
    }

    func stagePhoto(_ data: Data, to path: String) throws -> StagedPhoto {
        try StagedPhoto.write(data, for: createOutLocation(path))
    }

    func writeHealth(_ data: Data, named name: String) throws -> String {
        let location = try createOutLocation("\(HealthFiles.folderName)/\(name)")
        try HealthFiles.write(data, to: location.url)
        return location.agentPath
    }

    func copy(_ source: URL, to path: String) throws -> String {
        try healthFiles?.requireNoHealth(at: source)
        let location = try createOutLocation(path)
        if FileManager.default.fileExists(atPath: location.url.path(percentEncoded: false)) {
            try FileManager.default.removeItem(at: location.url)
        }
        try FileManager.default.copyItem(at: source, to: location.url)
        return location.agentPath
    }

    func isOutFolder(_ path: String) -> Bool {
        findLocation(path)?.root == .out
    }

    func moveNew(_ source: URL, to path: String) throws -> String {
        let location = try createOutLocation(path)
        try FileManager.default.moveItem(at: source, to: location.url)
        return location.agentPath
    }

    private func findOutLocation(_ path: String) throws -> AppFileLocation {
        let firstRoot = Self.findRoot(path)
        if let firstRoot, firstRoot != .out {
            throw UsageError(Self.outOnlyMessage)
        }
        let named = firstRoot == .out ? path : AppFileRoot.out.name + "/" + path
        guard let location = findLocation(named), location.root == .out, !location.isRoot else {
            throw UsageError(Self.outOnlyMessage)
        }
        return location
    }

    private func createOutLocation(_ path: String) throws -> AppFileLocation {
        let location = try findOutLocation(path)
        try FileManager.default.createDirectory(
            at: location.url.deletingLastPathComponent(),
            withIntermediateDirectories: true
        )
        return location
    }

    private static func isAgentFolderName(_ name: String) -> Bool {
        !name.isEmpty && name != "." && name != ".." && name.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_" || $0 == ".") }
    }

    private static func parseParts(_ path: String) -> [String]? {
        var trimmed = Substring(path.trimmingCharacters(in: .whitespaces))
        if trimmed.hasPrefix("~/") {
            trimmed = trimmed.dropFirst(2)
        }
        let parts = trimmed.split(separator: "/").map(String.init).filter { $0 != "." }
        guard !parts.isEmpty, !parts.contains("..") else {
            return nil
        }
        return parts
    }

    private static func isInside(_ url: URL, root: URL) -> Bool {
        let rootPath = resolve(root)
        let resolved = resolve(url)
        let prefix = rootPath.hasSuffix("/") ? rootPath : rootPath + "/"
        return resolved == rootPath || resolved.hasPrefix(prefix) || resolved + "/" == prefix
    }

    private static func resolve(_ url: URL) -> String {
        var current = url.standardizedFileURL
        var missing: [String] = []
        while !FileManager.default.fileExists(atPath: current.path(percentEncoded: false)) {
            let parent = current.deletingLastPathComponent()
            if parent == current {
                break
            }
            missing.insert(current.lastPathComponent, at: 0)
            current = parent
        }
        let base = current.resolvingSymlinksInPath()
        return missing.reduce(base) { $0.appending(path: $1) }.path(percentEncoded: false)
    }
}
