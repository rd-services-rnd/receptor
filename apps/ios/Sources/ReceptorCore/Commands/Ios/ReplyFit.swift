public struct ReplyFit: Sendable, Equatable {
    public static let maxBytes = 16 * 1024

    public let text: String
    public let isCut: Bool

    public static func build(_ text: String, keepingLines: Int, maxBytes: Int = maxBytes) -> ReplyFit {
        guard text.utf8.count > maxBytes else {
            return ReplyFit(text: text, isCut: false)
        }
        var kept = ""
        var sizeBytes = 0
        for (index, line) in text.split(separator: "\n").enumerated() {
            sizeBytes += line.utf8.count + 1
            if index >= keepingLines, sizeBytes > maxBytes {
                break
            }
            kept += line + "\n"
        }
        return ReplyFit(text: kept, isCut: kept.utf8.count < text.utf8.count)
    }
}
