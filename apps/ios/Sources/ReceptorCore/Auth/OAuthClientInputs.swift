import Foundation

public enum OAuthInputError: Error, Equatable, Sendable {
    case invalidPercentEncoding
}

public struct BasicCredentials: Equatable, Hashable, Sendable {
    public let clientId: String
    public let secret: String

    public init(clientId: String, secret: String) {
        self.clientId = clientId
        self.secret = secret
    }

    public func toPair() -> (String, String) {
        (clientId, secret)
    }

    public static func parse(_ header: String?, recordInputFailure: (String) -> Void) throws -> BasicCredentials? {
        guard let header, header.lowercased().hasPrefix("basic ") else {
            return nil
        }
        let tokenPart = String(header.dropFirst(6)).trimmingCharacters(in: .whitespacesAndNewlines)
        guard let decodedData = Data(base64Encoded: tokenPart),
              let decoded = String(data: decodedData, encoding: .utf8) else {
            recordInputFailure("Invalid OAuth Basic encoding")
            return nil
        }
        guard let separator = decoded.firstIndex(of: ":") else {
            return nil
        }
        let rawId = String(decoded[..<separator])
        let rawSecret = String(decoded[decoded.index(after: separator)...])
        return BasicCredentials(
            clientId: try decodeFormUrlComponent(rawId),
            secret: try decodeFormUrlComponent(rawSecret)
        )
    }

    private static func decodeFormUrlComponent(_ text: String) throws -> String {
        let bytes = Array(text.utf8)
        var out: [UInt8] = []
        out.reserveCapacity(bytes.count)
        var index = 0
        while index < bytes.count {
            let byte = bytes[index]
            if byte == 0x2b {
                out.append(0x20)
                index += 1
            } else if byte == 0x25 {
                guard index + 2 < bytes.count,
                      let high = hexNibble(bytes[index + 1]),
                      let low = hexNibble(bytes[index + 2]) else {
                    throw OAuthInputError.invalidPercentEncoding
                }
                out.append((high << 4) | low)
                index += 3
            } else {
                out.append(byte)
                index += 1
            }
        }
        guard let result = String(bytes: out, encoding: .utf8) else {
            throw OAuthInputError.invalidPercentEncoding
        }
        return result
    }

    private static func hexNibble(_ byte: UInt8) -> UInt8? {
        switch byte {
        case 0x30...0x39: byte - 0x30
        case 0x41...0x46: byte - 0x41 + 10
        case 0x61...0x66: byte - 0x61 + 10
        default: nil
        }
    }
}

public enum ClientIdInput: Equatable, Hashable, Sendable {
    case registered(String)
    case metadataUrl(String)
    case missing

    public static func parse(_ value: String?) -> ClientIdInput {
        guard let value else {
            return .missing
        }
        if value.hasPrefix("https://") {
            return .metadataUrl(value)
        }
        return .registered(value)
    }
}

public enum ClientName {
    public static let limit = 80
    static let unnamed = "Unnamed client"

    public static func parse(_ raw: String?) -> String? {
        guard let raw else {
            return nil
        }
        var visible = ""
        for scalar in raw.unicodeScalars {
            let category = scalar.properties.generalCategory
            if scalar.properties.isWhitespace || isBreakCategory(category) {
                visible.append(" ")
            } else if !isHiddenCategory(category) {
                visible.unicodeScalars.append(scalar)
            }
        }
        let collapsed = collapseSpaces(visible).trimmingCharacters(in: .whitespaces)
        let truncated = takeWholeUtf16(collapsed, limit: limit).trimmingCharacters(in: .whitespaces)
        return truncated.isEmpty ? nil : truncated
    }

    private static func isBreakCategory(_ category: Unicode.GeneralCategory) -> Bool {
        category == .lineSeparator || category == .paragraphSeparator || category == .spaceSeparator
    }

    private static func isHiddenCategory(_ category: Unicode.GeneralCategory) -> Bool {
        category == .control
            || category == .format
            || category == .privateUse
            || category == .surrogate
            || category == .unassigned
    }

    private static func collapseSpaces(_ text: String) -> String {
        var result = ""
        var previousWasSpace = false
        for character in text {
            if character == " " {
                if !previousWasSpace {
                    result.append(" ")
                    previousWasSpace = true
                }
            } else {
                result.append(character)
                previousWasSpace = false
            }
        }
        return result
    }

    private static func takeWholeUtf16(_ text: String, limit: Int) -> String {
        let utf16 = text.utf16
        guard utf16.count > limit else {
            return text
        }
        var codeUnits = 0
        var end = text.unicodeScalars.startIndex
        for index in text.unicodeScalars.indices {
            let scalar = text.unicodeScalars[index]
            let step = scalar.utf16.count
            if codeUnits + step > limit {
                break
            }
            codeUnits += step
            end = text.unicodeScalars.index(after: index)
        }
        return String(text.unicodeScalars[..<end])
    }
}

public enum ClientMetadataBody: Equatable, Sendable {
    case document([String: JsonValue])
    case invalid

    public static func parse(_ body: String, recordInputFailure: (String) -> Void) -> ClientMetadataBody {
        guard let parsed = tryParseMetadataJson(body, recordInputFailure: recordInputFailure) else {
            return .invalid
        }
        if case .object(let metadata) = parsed {
            return .document(metadata)
        }
        return .invalid
    }

    private static func tryParseMetadataJson(_ body: String, recordInputFailure: (String) -> Void) -> JsonValue? {
        do {
            return try JsonValue.parseData(Data(body.utf8))
        } catch {
            recordInputFailure("Invalid OAuth client metadata JSON")
            return nil
        }
    }
}

public enum RegistrationInput: Equatable, Sendable {
    case refused(AuthReply)
    case client(redirectUris: [String], authMethod: String, name: String)

    public static func parse(
        _ metadata: [String: JsonValue],
        recordInputFailure: (String) -> Void
    ) -> RegistrationInput {
        let redirects = metadata.oauthRedirectUris.map { OAuthUriInput.parse($0, recordInputFailure: recordInputFailure) }
        if redirects.isEmpty {
            return refused("invalid_redirect_uri", "redirect_uris is required")
        }
        if let invalid = redirects.first(where: { !$0.isRedirectAllowed }) {
            return refused("invalid_redirect_uri", "Redirect URI not allowed: \(invalid.value)")
        }
        if let grants = metadata["grant_types"]?.arrayValue?.compactMap(\.oauthPrimitiveContent),
           !grants.contains("authorization_code") {
            return refused("invalid_client_metadata", "Only the authorization_code grant is supported")
        }
        let method = metadata.oauthText("token_endpoint_auth_method") ?? "none"
        let supportedMethods = ["none", "client_secret_post", "client_secret_basic"]
        if !supportedMethods.contains(method) {
            return refused("invalid_client_metadata", "Unsupported token_endpoint_auth_method: \(method)")
        }
        let name = ClientName.parse(metadata.oauthText("client_name"))
            ?? redirects.first?.receiver
            ?? ClientName.unnamed
        return .client(redirectUris: redirects.map(\.value), authMethod: method, name: name)
    }

    private static func refused(_ code: String, _ description: String) -> RegistrationInput {
        .refused(AuthServer.oauthError(status: 400, error: code, description: description))
    }
}

extension Dictionary where Key == String, Value == JsonValue {
    func oauthText(_ key: String) -> String? {
        self[key]?.oauthPrimitiveContent
    }

    var oauthRedirectUris: [String] {
        self["redirect_uris"]?.arrayValue?.compactMap(\.oauthPrimitiveContent) ?? []
    }
}

extension JsonValue {
    var oauthPrimitiveContent: String? {
        switch self {
        case .string(let value):
            value
        case .bool(let value):
            value ? "true" : "false"
        case .int(let value):
            String(value)
        case .double(let value):
            if let exact = Int64(exactly: value) {
                String(exact)
            } else {
                String(value)
            }
        case .null, .array, .object:
            nil
        }
    }
}
