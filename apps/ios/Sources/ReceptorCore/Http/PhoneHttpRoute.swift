import Foundation

public enum PhoneHttpRoute: CaseIterable, Sendable, Equatable, Hashable {
    case home
    case mcp
    case mcpInBrowser
    case protectedResource
    case protectedResourceForMcp
    case authorizationServer
    case authorizationServerForMcp
    case openIdConfiguration
    case register
    case authorize
    case authorizeWait
    case token
    case health

    public static let protectedResourcePath = "/.well-known/oauth-protected-resource"
    public static let authorizationServerPath = "/.well-known/oauth-authorization-server"
    public static let openIdConfigurationPath = "/.well-known/openid-configuration"
    public static let registerPath = "/register"

    public var methods: Set<String> {
        switch self {
        case .mcp, .register, .token:
            ["POST"]
        case .mcpInBrowser:
            ["GET", "DELETE"]
        case .home, .protectedResource, .protectedResourceForMcp, .authorizationServer,
             .authorizationServerForMcp, .openIdConfiguration, .authorize, .authorizeWait, .health:
            ["GET"]
        }
    }

    public var path: String {
        switch self {
        case .home:
            "/"
        case .mcp, .mcpInBrowser:
            GatewayPath.mcp.path
        case .protectedResource:
            Self.protectedResourcePath
        case .protectedResourceForMcp:
            Self.protectedResourcePath + GatewayPath.mcp.path
        case .authorizationServer:
            Self.authorizationServerPath
        case .authorizationServerForMcp:
            Self.authorizationServerPath + GatewayPath.mcp.path
        case .openIdConfiguration:
            Self.openIdConfigurationPath
        case .register:
            Self.registerPath
        case .authorize:
            GatewayPath.authorize.path
        case .authorizeWait:
            GatewayPath.authorizeWait.path
        case .token:
            GatewayPath.token.path
        case .health:
            GatewayPath.health.path
        }
    }

    public static func find(method: String, path: String) -> PhoneHttpRoute? {
        allCases.first { $0.path == path && $0.methods.contains(method) }
    }
}
