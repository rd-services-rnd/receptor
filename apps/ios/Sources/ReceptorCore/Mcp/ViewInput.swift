import Foundation

public struct ViewInput: Sendable, Equatable {
    public static let defaultMaxPx = 1568
    public static let defaultLines = 200
    static let pathKey = "path"
    static let linesKey = "lines"
    static let cropKey = "crop"
    static let maxPxKey = "max_px"

    public struct Crop: Sendable, Equatable {
        public let x: Int
        public let y: Int
        public let width: Int
        public let height: Int

        public init(x: Int, y: Int, width: Int, height: Int) {
            self.x = x
            self.y = y
            self.width = width
            self.height = height
        }

        public func toArray() -> [Int] {
            [x, y, width, height]
        }

        public func isInside(imageWidth: Int, imageHeight: Int) -> Bool {
            Self.isInside(start: x, length: width, limit: imageWidth) && Self.isInside(start: y, length: height, limit: imageHeight)
        }

        private static func isInside(start: Int, length: Int, limit: Int) -> Bool {
            start >= 0 && length > 0 && length <= limit && start <= limit - length
        }
    }

    public struct LineRange: Sendable, Equatable {
        public let first: Int
        public let last: Int

        public init(first: Int, last: Int) {
            self.first = first
            self.last = last
        }
    }

    public let path: String
    public let crop: Result<Crop?, ToolInputError>
    public let maxPx: Int
    public let lines: Result<LineRange, ToolInputError>

    private init(
        path: String,
        crop: Result<Crop?, ToolInputError>,
        maxPx: Int,
        lines: Result<LineRange, ToolInputError>
    ) {
        self.path = path
        self.crop = crop
        self.maxPx = maxPx
        self.lines = lines
    }

    public static func parse(
        _ args: [String: JsonValue],
        recordInputFailure: (String) -> Void
    ) throws -> ViewInput {
        guard let path = args.findNonBlankText(pathKey) else {
            throw ToolInputError("path is required")
        }
        let cropResult: Result<Crop?, ToolInputError>
        if let cropSpec = args.findText(cropKey) {
            do {
                cropResult = .success(try parseCrop(cropSpec))
            } catch let error as ToolInputError {
                recordInputFailure("Invalid view crop")
                cropResult = .failure(error)
            }
        } else {
            cropResult = .success(nil)
        }
        let rawMaxPx = args[maxPxKey]?.toIntLossy() ?? defaultMaxPx
        let clampedMaxPx = min(max(rawMaxPx, 64), 4096)
        let linesResult: Result<LineRange, ToolInputError>
        if let linesSpec = args.findText(linesKey) {
            do {
                linesResult = .success(try parseLines(linesSpec))
            } catch let error as ToolInputError {
                recordInputFailure("Invalid view lines")
                linesResult = .failure(error)
            }
        } else {
            linesResult = .success(LineRange(first: 1, last: defaultLines))
        }
        return ViewInput(
            path: path,
            crop: cropResult,
            maxPx: clampedMaxPx,
            lines: linesResult
        )
    }

    private static func parseCrop(_ spec: String) throws -> Crop {
        let parts = spec.split(separator: ",", omittingEmptySubsequences: false)
        guard parts.count == 4 else {
            throw ToolInputError("crop is x,y,w,h in pixels")
        }
        let values = try parts.map { part -> Int in
            let trimmed = String(part).trimmingCharacters(in: .whitespacesAndNewlines)
            guard let value = Int(trimmed) else {
                throw ToolInputError("crop is x,y,w,h in pixels")
            }
            return value
        }
        return Crop(x: values[0], y: values[1], width: values[2], height: values[3])
    }

    private static func parseLines(_ spec: String) throws -> LineRange {
        let trimmed = spec.trimmingCharacters(in: .whitespacesAndNewlines)
        let parts = trimmed.split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false)
        guard !parts.isEmpty, parts.count <= 2 else {
            throw ToolInputError("lines looks like \"100-200\"")
        }
        let startPart = String(parts[0])
        guard !startPart.isEmpty, isAsciiDigits(startPart), let parsedFirst = Int(startPart) else {
            throw ToolInputError("lines looks like \"100-200\"")
        }
        let first = max(parsedFirst, 1)
        let last: Int
        if parts.count == 2 && !parts[1].isEmpty {
            let endPart = String(parts[1])
            guard isAsciiDigits(endPart), let parsedLast = Int(endPart) else {
                throw ToolInputError("lines looks like \"100-200\"")
            }
            last = parsedLast
        } else {
            let (sum, overflow) = first.addingReportingOverflow(defaultLines - 1)
            last = overflow ? Int.max : sum
        }
        if last < first {
            throw ToolInputError("lines: the end comes before the start")
        }
        return LineRange(first: first, last: last)
    }

    private static func isAsciiDigits(_ text: String) -> Bool {
        text.unicodeScalars.allSatisfy { $0.value >= 0x30 && $0.value <= 0x39 }
    }
}
