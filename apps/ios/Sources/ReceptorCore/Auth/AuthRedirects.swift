import Foundation

extension AuthServer {
    public static func oauthError(status: Int, error: String, description: String) -> AuthReply {
        AuthReply(
            status: status,
            body: [
                "error": .string(error),
                "error_description": .string(description),
            ]
        )
    }

    public static func redirectMatches(
        _ registered: String,
        requested: OAuthUriInput,
        recordInputFailure: (String) -> Void
    ) -> Bool {
        if registered.utf8.elementsEqual(requested.value.utf8) {
            return true
        }
        let parsed = OAuthUriInput.parse(registered, recordInputFailure: recordInputFailure)
        guard case .parsed = parsed else {
            return false
        }
        return parsed.matchesRedirect(requested)
    }

    public static func pageError(_ message: String) -> AuthorizeReply {
        AuthorizeReply(kind: "error", message: message)
    }

    public static func sameResource(_ a: String, _ b: String) -> Bool {
        trimTrailingSlash(a) == trimTrailingSlash(b)
    }

    static func buildRedirect(_ base: String, params: [(String, String)]) -> String {
        let query = params
            .map { formUrlEncode($0.0) + "=" + formUrlEncode($0.1) }
            .joined(separator: "&")
        return base + (base.contains("?") ? "&" : "?") + query
    }

    static func errorRedirect(
        base: String,
        error: String,
        description: String,
        state: String?,
        issuer: String
    ) -> String {
        var params: [(String, String)] = [
            ("error", error),
            ("error_description", description),
        ]
        if let state {
            params.append(("state", state))
        }
        params.append(("iss", issuer))
        return buildRedirect(base, params: params)
    }

    private static func trimTrailingSlash(_ text: String) -> String {
        var result = text
        while result.last == "/" {
            result.removeLast()
        }
        return result
    }

    static func formUrlEncode(_ value: String) -> String {
        let hex = Array("0123456789ABCDEF".utf8)
        var out: [UInt8] = []
        out.reserveCapacity(value.utf8.count)
        for byte in value.utf8 {
            if byte == 0x20 {
                out.append(0x2b)
            } else if isFormUnreserved(byte) {
                out.append(byte)
            } else {
                out.append(0x25)
                out.append(hex[Int(byte >> 4)])
                out.append(hex[Int(byte & 0x0f)])
            }
        }
        return String(decoding: out, as: UTF8.self)
    }

    private static func isFormUnreserved(_ byte: UInt8) -> Bool {
        (byte >= 0x41 && byte <= 0x5a)
            || (byte >= 0x61 && byte <= 0x7a)
            || (byte >= 0x30 && byte <= 0x39)
            || byte == 0x2d
            || byte == 0x5f
            || byte == 0x2e
            || byte == 0x2a
    }
}
