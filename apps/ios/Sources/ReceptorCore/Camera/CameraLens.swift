public enum CameraLens: String, CaseIterable, Sendable, Equatable {
    case back = "back"
    case front = "front"

    static let option = "lens"
    static let choices = allCases.map(\.key).joined(separator: "|")

    public var key: String {
        rawValue
    }

    public var label: String {
        "\(key) camera"
    }

    public static func parse(_ call: IosCommandCall) throws -> CameraLens {
        guard call.args.listAll(option).count <= 1 else {
            throw UsageError("Use cam photo [--lens back|front] [--out PATH].")
        }
        guard let text = call.args.findOpt(option) else {
            return .back
        }
        guard let lens = CameraLens(rawValue: text) else {
            throw UsageError("Use --lens back or --lens front.")
        }
        return lens
    }

    static func find(_ call: IosCommandCall) -> CameraLens? {
        do {
            return try parse(call)
        } catch {
            return nil
        }
    }
}
