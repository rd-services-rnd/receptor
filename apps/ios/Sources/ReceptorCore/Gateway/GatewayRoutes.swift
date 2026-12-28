import Foundation

public enum GatewayBodyLimit: CaseIterable, Sendable, Equatable, Hashable {
    case register
    case token
    case mcp
    case clientMetadata
    case narrow
    case gatewayUpload

    private static let kib: Int64 = 1024
    private static let mib: Int64 = 1024 * kib

    public var maxBytes: Int64 {
        switch self {
        case .register, .token, .clientMetadata:
            64 * Self.kib
        case .mcp, .gatewayUpload:
            4 * Self.mib
        case .narrow:
            4 * Self.kib
        }
    }
}

public enum GatewayPath: CaseIterable, Sendable, Equatable, Hashable {
    case mcp
    case authorize
    case authorizeWait
    case token
    case activity
    case health
    case narrow

    public var method: String {
        switch self {
        case .mcp, .token, .narrow:
            "POST"
        case .authorize, .authorizeWait, .activity, .health:
            "GET"
        }
    }

    public var path: String {
        switch self {
        case .mcp:
            "/mcp"
        case .authorize:
            "/authorize"
        case .authorizeWait:
            "/authorize/wait"
        case .token:
            "/token"
        case .activity:
            "/activity"
        case .health:
            "/health"
        case .narrow:
            "/narrow"
        }
    }

    public static func find(method: String, path: String) -> GatewayPath? {
        allCases.first { $0.method == method && $0.path == path }
    }
}

public enum FileLinkRoute: CaseIterable, Sendable, Equatable, Hashable {
    case download
    case uploadPage
    case uploadPost
    case uploadPut

    public static let downloadPrefix = "/f"
    public static let uploadPrefix = "/u"

    public var method: String {
        switch self {
        case .download, .uploadPage:
            "GET"
        case .uploadPost:
            "POST"
        case .uploadPut:
            "PUT"
        }
    }

    public var template: String {
        switch self {
        case .download:
            "\(Self.downloadPrefix)/{token}/{name?}"
        case .uploadPage:
            "\(Self.uploadPrefix)/{token}"
        case .uploadPost, .uploadPut:
            "\(Self.uploadPrefix)/{token}/{name?}"
        }
    }
}

public struct FileLinkMatch: Equatable, Sendable {
    public let route: FileLinkRoute
    public let token: String
    public let name: String?

    public init(route: FileLinkRoute, token: String, name: String?) {
        self.route = route
        self.token = token
        self.name = name
    }
}

public enum FileLinkPath {
    private static let tokenParameter = "token"
    private static let nameParameter = "name"

    public static func find(method: String, path: String) -> FileLinkMatch? {
        guard path.hasPrefix("/") else {
            return nil
        }
        for route in FileLinkRoute.allCases {
            if let found = match(route: route, method: method, path: path) {
                return found
            }
        }
        return nil
    }

    private static func match(
        route: FileLinkRoute,
        method: String,
        path: String
    ) -> FileLinkMatch? {
        guard route.method == method else {
            return nil
        }
        let actual = splitSegments(path)
        let pattern = splitSegments(route.template)
        guard actual.count <= pattern.count else {
            return nil
        }
        var values: [String: String] = [:]
        for (index, part) in pattern.enumerated() {
            let segment = index < actual.count ? actual[index] : nil
            if let parameter = parseParameter(part) {
                guard let segment else {
                    if parameter.isOptional {
                        continue
                    }
                    return nil
                }
                if let decoded = GatewayInput.decodePercent(segment, plusAsSpace: false) {
                    values[parameter.name] = decoded
                } else if parameter.name != nameParameter {
                    return nil
                }
            } else {
                guard segment == part else {
                    return nil
                }
            }
        }
        guard let token = values[tokenParameter], isValidToken(token) else {
            return nil
        }
        let name = values[nameParameter].flatMap { $0.isEmpty ? nil : $0 }
        return FileLinkMatch(route: route, token: token, name: name)
    }

    private static func splitSegments(_ path: String) -> [String] {
        var slice = Substring(path)
        if slice.hasPrefix("/") {
            slice = slice.dropFirst()
        }
        if slice.hasSuffix("/") {
            slice = slice.dropLast()
        }
        return slice.split(separator: "/", omittingEmptySubsequences: false).map(String.init)
    }

    private static func parseParameter(_ part: String) -> (name: String, isOptional: Bool)? {
        guard part.hasPrefix("{"), part.hasSuffix("}") else {
            return nil
        }
        var inner = part.dropFirst().dropLast()
        let isOptional = inner.hasSuffix("?")
        if isOptional {
            inner = inner.dropLast()
        }
        guard !inner.isEmpty, inner.unicodeScalars.allSatisfy({ $0.value >= 0x61 && $0.value <= 0x7a }) else {
            return nil
        }
        return (String(inner), isOptional)
    }

    private static func isValidToken(_ token: String) -> Bool {
        guard !token.isEmpty else {
            return false
        }
        return token.utf8.allSatisfy { byte in
            (byte >= 0x41 && byte <= 0x5a)
                || (byte >= 0x61 && byte <= 0x7a)
                || (byte >= 0x30 && byte <= 0x39)
                || byte == 0x5f
                || byte == 0x2d
        }
    }
}
