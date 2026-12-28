import Foundation

public struct MultipartForm: Sendable, Equatable {
    public struct File: Sendable, Equatable {
        public let name: String
        public let bytes: Data
    }

    private struct DelimiterLine {
        let start: Data.Index
        let end: Data.Index
        let isLast: Bool
    }

    static let contentType = "multipart/form-data"
    static let maxBoundaryLength = 70
    private static let boundaryParameter = "boundary"
    private static let fileNameParameter = "filename"
    private static let dispositionHeader = "content-disposition"
    private static let lineEnd = Data("\r\n".utf8)
    private static let headerEnd = Data("\r\n\r\n".utf8)
    private static let dashes = Data("--".utf8)
    private static let maxHeaderBytes = 8192

    public let files: [File]

    static func isForm(contentType value: String?) -> Bool {
        let type = value?.split(separator: ";").first?.trimmingCharacters(in: .whitespaces)
        return type?.lowercased() == contentType
    }

    static func find(contentType: String, body: Data) -> MultipartForm? {
        guard let boundary = findParameter(boundaryParameter, in: contentType),
              !boundary.isEmpty, boundary.utf8.count <= maxBoundaryLength else {
            return nil
        }
        let opening = dashes + Data(boundary.utf8)
        let delimiter = lineEnd + opening
        guard var line = findOpeningLine(in: body, opening: opening, delimiter: delimiter) else {
            return nil
        }
        var files: [File] = []
        while !line.isLast {
            guard let headers = findHeaders(body[line.end...]),
                  let next = findDelimiterLine(in: body[headers.bodyStart...], delimiter: delimiter) else {
                return nil
            }
            if let name = headers.fileName, !(name.isEmpty && headers.bodyStart == next.start) {
                files.append(File(name: name, bytes: Data(body[headers.bodyStart..<next.start])))
            }
            line = next
        }
        return MultipartForm(files: files)
    }

    private static func findOpeningLine(in body: Data, opening: Data, delimiter: Data) -> DelimiterLine? {
        let firstLine = body.starts(with: opening)
            ? parseDelimiterLine(in: body, boundary: body.startIndex..<body.index(body.startIndex, offsetBy: opening.count))
            : nil
        return firstLine ?? findDelimiterLine(in: body, delimiter: delimiter)
    }

    private static func findDelimiterLine(in body: Data, delimiter: Data) -> DelimiterLine? {
        var rest = body
        while let boundary = rest.range(of: delimiter) {
            if let line = parseDelimiterLine(in: rest, boundary: boundary) {
                return line
            }
            rest = rest[boundary.upperBound...]
        }
        return nil
    }

    private static func parseDelimiterLine(in body: Data, boundary: Range<Data.Index>) -> DelimiterLine? {
        let rest = body[boundary.upperBound...]
        let isLast = rest.starts(with: dashes)
        let end = isLast ? rest.dropFirst(dashes.count) : rest.drop { $0 == UInt8(ascii: " ") || $0 == UInt8(ascii: "\t") }
        guard end.starts(with: lineEnd) || (isLast && end.isEmpty) else {
            return nil
        }
        return DelimiterLine(start: boundary.lowerBound, end: end.startIndex, isLast: isLast)
    }

    private static func findHeaders(_ part: Data) -> (fileName: String?, bodyStart: Data.Index)? {
        guard let end = part.prefix(maxHeaderBytes).range(of: headerEnd) else {
            return nil
        }
        let lines = String(decoding: part[..<end.lowerBound], as: UTF8.self).components(separatedBy: "\r\n")
        let disposition = lines.first { $0.lowercased().hasPrefix(dispositionHeader + ":") }
        return (disposition.flatMap { findParameter(fileNameParameter, in: $0) }, end.upperBound)
    }

    private static func findParameter(_ name: String, in header: String) -> String? {
        var rest = Substring(header)
        while let separator = rest.firstIndex(of: ";") {
            rest = rest[rest.index(after: separator)...].drop { $0 == " " || $0 == "\t" }
            guard let equals = rest.firstIndex(where: { $0 == "=" || $0 == ";" }), rest[equals] == "=" else {
                continue
            }
            let isWanted = rest[..<equals].lowercased() == name
            let (value, end) = readValue(rest[rest.index(after: equals)...])
            if isWanted {
                return value
            }
            rest = end
        }
        return nil
    }

    private static func readValue(_ text: Substring) -> (value: String, rest: Substring) {
        guard text.first == "\"" else {
            let end = text.firstIndex(of: ";") ?? text.endIndex
            return (text[..<end].trimmingCharacters(in: .whitespaces), text[end...])
        }
        var value = ""
        var index = text.index(after: text.startIndex)
        while index < text.endIndex, text[index] != "\"" {
            let next = text.index(after: index)
            if text[index] == "\\", next < text.endIndex, text[next] == "\"" || text[next] == "\\" {
                index = next
            }
            value.append(text[index])
            index = text.index(after: index)
        }
        return (value, index < text.endIndex ? text[text.index(after: index)...] : "")
    }
}
