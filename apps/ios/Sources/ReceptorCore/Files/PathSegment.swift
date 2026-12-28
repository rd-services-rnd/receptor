import Foundation

public enum PathSegment {
    private static let unreserved = Set("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~".utf8)
    private static let hexRadix = 16
    private static let escapeDigits = 2

    public static func encode(_ text: String) -> String {
        var out = ""
        for byte in text.utf8 {
            if unreserved.contains(byte) {
                out.unicodeScalars.append(Unicode.Scalar(byte))
            } else {
                let hex = String(byte, radix: hexRadix, uppercase: true)
                out += "%" + String(repeating: "0", count: escapeDigits - hex.count) + hex
            }
        }
        return out
    }
}
