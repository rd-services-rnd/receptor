import Foundation

public enum TrafficPath: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case tailnet = "tailnet"
    case local = "local"

    public static let heartbeatPrefix = "traffic_"

    public var key: String {
        rawValue
    }

    public var heartbeatKey: String {
        Self.heartbeatPrefix + rawValue
    }
}

public enum HostAdmission: Sendable, Equatable, Hashable {
    case admitted(base: String, path: TrafficPath)
    case refused
}

public struct HttpOriginInput: Sendable, Equatable, Hashable {
    public let isTailnet: Bool
    public let requestHost: String

    public init(isTailnet: Bool, requestHost: String) {
        self.isTailnet = isTailnet
        self.requestHost = requestHost
    }

    public static func parse(peerAddress: String, requestHost: String) -> HttpOriginInput {
        HttpOriginInput(isTailnet: isTailnetAddress(peerAddress), requestHost: requestHost)
    }
}

public struct HostAllowList: Sendable, Equatable {
    private struct DirectHost: Hashable, Sendable {
        let name: String
        let port: Int

        func toBase() -> String {
            port == HostAllowList.httpPort ? "http://\(name)" : "http://\(name):\(port)"
        }
    }

    private static let httpPort = 80
    private static let loopbackNames = ["127.0.0.1", "localhost"]

    private let directHosts: Set<DirectHost>
    private let tailnetOnlyHosts: Set<DirectHost>
    private let origins: Set<String>

    private init(directHosts: Set<DirectHost>, tailnetOnlyHosts: Set<DirectHost>) {
        self.directHosts = directHosts
        self.tailnetOnlyHosts = tailnetOnlyHosts
        self.origins = Set(directHosts.union(tailnetOnlyHosts).map { $0.toBase() })
    }

    public func admit(_ input: HttpOriginInput) -> HostAdmission {
        let base = findDirectBase(input.requestHost)
            ?? (input.isTailnet ? findTailnetOnlyBase(input.requestHost) : nil)
        let path: TrafficPath = input.isTailnet ? .tailnet : .local
        if let base {
            return .admitted(base: base, path: path)
        }
        return .refused
    }

    public func isOriginAllowed(_ origin: String) -> Bool {
        let trimmed = origin.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalized = Self.trimTrailing("/", from: trimmed).lowercased()
        return origins.contains(normalized)
    }

    public static func build(
        port: Int,
        tailnetAddress: String?,
        tailnetName: String?,
        localAddresses: [String] = []
    ) -> HostAllowList {
        let trimmedName = tailnetName?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let cleanedName = trimmedName.map { trimTrailing(".", from: $0) }
        let fullName = cleanedName.flatMap { $0.contains(".") ? $0 : nil }
        let shortName = fullName.map { name in
            if let dot = name.firstIndex(of: ".") {
                return String(name[..<dot])
            }
            return name
        }

        let directCandidates = loopbackNames + localAddresses + [tailnetAddress, fullName].compactMap { $0 }
        let directHosts = Set(directCandidates.compactMap { toDirectHost($0, port: port) })
        let tailnetOnlyHosts = Set([shortName].compactMap { $0 }.compactMap { toDirectHost($0, port: port) })
        return HostAllowList(directHosts: directHosts, tailnetOnlyHosts: tailnetOnlyHosts)
    }

    private func findDirectBase(_ host: String) -> String? {
        guard let parsed = Self.parseDirectHost(host), directHosts.contains(parsed) else {
            return nil
        }
        return parsed.toBase()
    }

    private func findTailnetOnlyBase(_ host: String) -> String? {
        guard let parsed = Self.parseDirectHost(host), tailnetOnlyHosts.contains(parsed) else {
            return nil
        }
        return parsed.toBase()
    }

    private static func toDirectHost(_ name: String, port: Int) -> DirectHost? {
        let value = name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !value.isEmpty else {
            return nil
        }
        return DirectHost(name: value, port: port)
    }

    private static func parseDirectHost(_ host: String) -> DirectHost? {
        let value = host.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !value.isEmpty else {
            return nil
        }
        let lastColon = value.lastIndex(of: ":")
        let lastBracket = value.lastIndex(of: "]")
        let hasPortSeparator: Bool
        if let lastColon {
            if let lastBracket {
                hasPortSeparator = lastColon > lastBracket
            } else {
                hasPortSeparator = true
            }
        } else {
            hasPortSeparator = false
        }
        guard hasPortSeparator, let colonIndex = lastColon else {
            return DirectHost(name: value, port: httpPort)
        }
        guard let port = Int(value[value.index(after: colonIndex)...]) else {
            return nil
        }
        return DirectHost(name: String(value[..<colonIndex]), port: port)
    }

    private static func trimTrailing(_ character: Character, from text: String) -> String {
        var result = text
        while result.last == character {
            result.removeLast()
        }
        return result
    }
}
