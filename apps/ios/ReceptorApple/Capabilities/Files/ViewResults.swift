import Foundation
import ReceptorCore

struct ShownFile: Sendable, Equatable {
    let outcome: ViewOutcome
    let bytes: Data

    init(_ outcome: ViewOutcome, bytes: Data = Data()) {
        self.outcome = outcome
        self.bytes = bytes
    }
}

enum ViewResults {
    static func build(_ shown: ShownFile) -> ToolResult {
        switch shown.outcome {
        case .outsideRoots(let path):
            failed("Can't show \(path): view only shows files under \(FileReachText.roots). \(FileReachText.askHint)")
        case .missing(let path):
            failed("No such file: \(path)")
        case .folder(let path):
            failed("Can't show \(path): it's a folder. Use receptor files list \(path).")
        case .unreadable(let path):
            failed("Can't read \(path).")
        case .undecodable(let path):
            failed("Couldn't decode \(path) as an image.")
        case .binary(let path, let sizeBytes):
            failed("Can't show \(path): it's binary (\(sizeBytes) bytes). view shows text and images.")
        case .inputRefused(let message):
            failed(message)
        case .image(let path, let mimeType, let width, let height, let sourceWidth, let sourceHeight, let crop):
            buildImage(
                path: path,
                mimeType: mimeType,
                shown: (width, height),
                source: (sourceWidth, sourceHeight),
                crop: crop,
                bytes: shown.bytes
            )
        case .text(let first, let last, let more, let cut):
            buildText(first: first, last: last, more: more, cut: cut, text: String(decoding: shown.bytes, as: UTF8.self))
        }
    }

    private static func failed(_ text: String) -> ToolResult {
        .text(text, isError: true)
    }

    private static func buildImage(
        path: String,
        mimeType: String,
        shown: (width: Int, height: Int),
        source: (width: Int, height: Int),
        crop: [Int]?,
        bytes: Data
    ) -> ToolResult {
        let cropText = crop.map { " cropped to " + $0.map(String.init).joined(separator: ",") } ?? ""
        let caption = "\(path): \(source.width)×\(source.height)\(cropText), shown at \(shown.width)×\(shown.height)"
        return ToolResult(
            content: [
                ToolResult.imageContent(base64: bytes.base64EncodedString(), mimeType: mimeType),
                ToolResult.textContent(caption),
            ],
            structured: .object([
                "width": .count(source.width),
                "height": .count(source.height),
                "shown_width": .count(shown.width),
                "shown_height": .count(shown.height),
            ])
        )
    }

    private static func buildText(first: Int, last: Int, more: Bool, cut: Bool, text: String) -> ToolResult {
        let note: String
        if last < first {
            note = "[no lines in that range]"
        } else if more {
            let cutText = cut ? ", cut at 16 KB" : ""
            note = "[lines \(first)-\(last)\(cutText); ask for lines=\"\(last + 1)-\(last + ViewInput.defaultLines)\" for more]"
        } else {
            note = "[lines \(first)-\(last), end of file]"
        }
        return .text(
            text + note,
            structured: .object([
                "first_line": .count(first),
                "last_line": .count(last),
                "more": .bool(more),
            ])
        )
    }
}
