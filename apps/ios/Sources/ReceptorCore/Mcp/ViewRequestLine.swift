import ReceptorProtocol

public enum ViewRequestLine {
    public static func build(agentPath: String, input: ViewInput, arguments: [String: JsonValue]) throws -> String {
        let lines = try input.lines.get()
        let crop = try input.crop.get()
        var words = [McpToolName.view.rawValue, agentPath]
        if arguments.findText(ViewInput.linesKey) != nil {
            words.append("\(ViewInput.linesKey)=\"\(lines.first)-\(lines.last)\"")
        }
        if let crop {
            words.append("\(ViewInput.cropKey)=\"\(crop.toArray().map(String.init).joined(separator: ","))\"")
        }
        if arguments[ViewInput.maxPxKey]?.toIntLossy() != nil {
            words.append("\(ViewInput.maxPxKey)=\(input.maxPx)")
        }
        return words.joined(separator: " ")
    }
}
