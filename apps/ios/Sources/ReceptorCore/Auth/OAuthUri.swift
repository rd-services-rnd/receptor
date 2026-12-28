import Foundation

public func isLoopbackHost(_ host: String?) -> Bool {
    guard let host else {
        return false
    }
    return host == "localhost"
        || host == "127.0.0.1"
        || host == "[::1]"
        || host == "::1"
        || host == "0:0:0:0:0:0:0:1"
}

public func isTailnetAddress(_ ip: String) -> Bool {
    let parts = ip.split(separator: ".", omittingEmptySubsequences: false).compactMap { Int($0) }
    return parts.count == 4 && parts[0] == 100 && (64...127).contains(parts[1])
}

public struct ParsedOAuthUri: Equatable, Hashable, Sendable {
    private static let webSchemes: Set<String> = ["https", "http"]

    public let value: String
    public let scheme: String?
    public let host: String?
    public let rawPath: String?
    public let rawQuery: String?
    public let fragment: String?

    public var receiver: String? {
        guard let scheme else {
            return nil
        }
        return Self.webSchemes.contains(scheme.lowercased()) ? host : "\(scheme)://"
    }

    public var isRedirectAllowed: Bool {
        if fragment != nil {
            return false
        }
        switch scheme?.lowercased() {
        case "https":
            return host != nil
        case "http":
            return isLoopbackHost(host)
        case nil, "javascript", "data", "file":
            return false
        case let value?:
            return value.contains(".")
        }
    }

    public func matchesLoopbackRedirect(_ other: ParsedOAuthUri) -> Bool {
        scheme == "http"
            && other.scheme == "http"
            && isLoopbackHost(host)
            && host == other.host
            && rawPath == other.rawPath
            && rawQuery == other.rawQuery
    }
}

public enum OAuthUriInput: Equatable, Hashable, Sendable {
    case invalid(String)
    case parsed(ParsedOAuthUri)

    public var value: String {
        switch self {
        case .invalid(let value): value
        case .parsed(let uri): uri.value
        }
    }

    public var host: String? {
        switch self {
        case .invalid: nil
        case .parsed(let uri): uri.host
        }
    }

    public var receiver: String? {
        switch self {
        case .invalid: nil
        case .parsed(let uri): uri.receiver
        }
    }

    public var isRedirectAllowed: Bool {
        switch self {
        case .invalid: false
        case .parsed(let uri): uri.isRedirectAllowed
        }
    }

    public func matchesRedirect(_ other: OAuthUriInput) -> Bool {
        if value.utf8.elementsEqual(other.value.utf8) {
            return true
        }
        guard case .parsed(let lhs) = self, case .parsed(let rhs) = other else {
            return false
        }
        return lhs.matchesLoopbackRedirect(rhs)
    }

    public static func parse(_ value: String, recordInputFailure: (String) -> Void) -> OAuthUriInput {
        guard let parsed = OAuthUriParser.parse(value) else {
            recordInputFailure("Invalid OAuth URI")
            return .invalid(value)
        }
        return .parsed(parsed)
    }
}

private enum OAuthUriParser {
    private enum Ascii {
        static let hash = UInt8(ascii: "#")
        static let percent = UInt8(ascii: "%")
        static let slash = UInt8(ascii: "/")
        static let colon = UInt8(ascii: ":")
        static let question = UInt8(ascii: "?")
        static let at = UInt8(ascii: "@")
        static let openBracket = UInt8(ascii: "[")
        static let closeBracket = UInt8(ascii: "]")
        static let digits = UInt8(ascii: "0")...UInt8(ascii: "9")
    }

    static func parse(_ value: String) -> ParsedOAuthUri? {
        guard areUriCharactersAndPercentsValid(value) else {
            return nil
        }
        let beforeFragment: String
        let fragment: String?
        if let hashIndex = value.utf8.firstIndex(of: Ascii.hash) {
            beforeFragment = String(value[..<hashIndex])
            fragment = String(value[value.utf8.index(after: hashIndex)...])
        } else {
            beforeFragment = value
            fragment = nil
        }

        let (scheme, ssp) = splitScheme(beforeFragment)
        if let scheme {
            guard isValidScheme(scheme), !ssp.isEmpty else {
                return nil
            }
            if ssp.utf8.first != Ascii.slash {
                return ParsedOAuthUri(
                    value: value,
                    scheme: scheme,
                    host: nil,
                    rawPath: nil,
                    rawQuery: nil,
                    fragment: fragment
                )
            }
        }

        let pathAndAuth: String
        let rawQuery: String?
        if let questionIndex = ssp.utf8.firstIndex(of: Ascii.question) {
            pathAndAuth = String(ssp[..<questionIndex])
            rawQuery = String(ssp[ssp.utf8.index(after: questionIndex)...])
        } else {
            pathAndAuth = ssp
            rawQuery = nil
        }

        let host: String?
        let rawPath: String?
        if pathAndAuth.utf8.starts(with: [Ascii.slash, Ascii.slash]) {
            let afterSlashes = pathAndAuth.utf8.dropFirst(2)
            let authority: String
            if let slashIndex = afterSlashes.firstIndex(of: Ascii.slash) {
                authority = String(pathAndAuth[afterSlashes.startIndex..<slashIndex])
                rawPath = String(pathAndAuth[slashIndex...])
            } else {
                authority = String(pathAndAuth[afterSlashes.startIndex...])
                rawPath = ""
            }
            guard !authority.isEmpty, !authority.utf8.contains(Ascii.at) else {
                return nil
            }
            host = parseServerHost(authority)
        } else {
            host = nil
            rawPath = pathAndAuth
        }

        return ParsedOAuthUri(
            value: value,
            scheme: scheme,
            host: host,
            rawPath: rawPath,
            rawQuery: rawQuery,
            fragment: fragment
        )
    }

    private static func areUriCharactersAndPercentsValid(_ value: String) -> Bool {
        let scalars = Array(value.unicodeScalars)
        var index = 0
        while index < scalars.count {
            let scalar = scalars[index]
            let code = scalar.value
            guard (0x21...0x7e).contains(code), !isDisallowedAscii(code) else {
                return false
            }
            if code == 0x25 {
                guard index + 2 < scalars.count,
                      isHexDigit(scalars[index + 1].value),
                      isHexDigit(scalars[index + 2].value) else {
                    return false
                }
                index += 3
                continue
            }
            index += 1
        }
        return true
    }

    private static func isDisallowedAscii(_ code: UInt32) -> Bool {
        switch code {
        case 0x22, 0x3c, 0x3e, 0x5c, 0x5e, 0x60, 0x7b, 0x7c, 0x7d:
            return true
        default:
            return false
        }
    }

    private static func isHexDigit(_ code: UInt32) -> Bool {
        (code >= 0x30 && code <= 0x39)
            || (code >= 0x41 && code <= 0x46)
            || (code >= 0x61 && code <= 0x66)
    }

    private static func splitScheme(_ text: String) -> (String?, String) {
        let delimiters = [Ascii.colon, Ascii.slash, Ascii.question]
        guard let index = text.utf8.firstIndex(where: delimiters.contains),
              text.utf8[index] == Ascii.colon,
              index != text.startIndex else {
            return (nil, text)
        }
        return (String(text[..<index]), String(text[text.utf8.index(after: index)...]))
    }

    private static func isValidScheme(_ scheme: String) -> Bool {
        guard let first = scheme.unicodeScalars.first, isAlpha(first.value) else {
            return false
        }
        return scheme.unicodeScalars.dropFirst().allSatisfy { code in
            isAlpha(code.value) || (code.value >= 0x30 && code.value <= 0x39) || code.value == 0x2b || code.value == 0x2d || code.value == 0x2e
        }
    }

    private static func isAlpha(_ code: UInt32) -> Bool {
        (code >= 0x41 && code <= 0x5a) || (code >= 0x61 && code <= 0x7a)
    }

    private static func parseServerHost(_ authority: String) -> String? {
        let bytes = authority.utf8
        if bytes.first == Ascii.openBracket {
            guard let closeIndex = bytes.firstIndex(of: Ascii.closeBracket) else {
                return nil
            }
            let afterLiteral = bytes.index(after: closeIndex)
            let tail = bytes[afterLiteral...]
            guard tail.isEmpty || (tail.first == Ascii.colon && isPort(tail.dropFirst())) else {
                return nil
            }
            let literal = authority[..<afterLiteral]
            return isValidIpv6Literal(literal.dropFirst().dropLast()) ? String(literal) : nil
        }
        let hostEnd = bytes.firstIndex(of: Ascii.colon) ?? bytes.endIndex
        let host = bytes[..<hostEnd]
        let notInAHost = [Ascii.openBracket, Ascii.closeBracket, Ascii.percent]
        guard !host.isEmpty, !host.contains(where: notInAHost.contains), isPort(bytes[hostEnd...].dropFirst()) else {
            return nil
        }
        return String(authority[..<hostEnd])
    }

    private static func isPort(_ bytes: Substring.UTF8View) -> Bool {
        bytes.allSatisfy(Ascii.digits.contains)
    }

    private static func isValidIpv6Literal(_ inner: Substring) -> Bool {
        guard !inner.isEmpty else {
            return false
        }
        return inner.unicodeScalars.allSatisfy { scalar in
            isHexDigit(scalar.value) || scalar.value == 0x3a || scalar.value == 0x2e
        }
    }
}
