import Foundation

public enum ExecMode: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case shell = "shell"
    case receptor = "receptor"

    public static let statusKey = "exec_mode"

    public static func find(_ key: String) -> ExecMode? {
        ExecMode(rawValue: key)
    }
}

public enum McpToolName: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case exec = "exec"
    case view = "view"

    public static func find(_ key: String) -> McpToolName? {
        McpToolName(rawValue: key)
    }
}

public struct McpToolPropertySchema: Codable, Sendable, Equatable {
    public let type: String
    public let minimum: Int?
    public let maximum: Int?

    public init(type: String, minimum: Int? = nil, maximum: Int? = nil) {
        self.type = type
        self.minimum = minimum
        self.maximum = maximum
    }
}

public struct McpToolInputSchema: Codable, Sendable, Equatable {
    public let type: String
    public let properties: [String: McpToolPropertySchema]
    public let required: [String]
    public let additionalProperties: Bool

    public init(
        type: String = "object",
        properties: [String: McpToolPropertySchema],
        required: [String],
        additionalProperties: Bool = false
    ) {
        self.type = type
        self.properties = properties
        self.required = required
        self.additionalProperties = additionalProperties
    }
}

public struct McpToolAnnotations: Codable, Sendable, Equatable {
    public let readOnlyHint: Bool?
    public let destructiveHint: Bool?
    public let openWorldHint: Bool?

    public init(
        readOnlyHint: Bool? = nil,
        destructiveHint: Bool? = nil,
        openWorldHint: Bool? = nil
    ) {
        self.readOnlyHint = readOnlyHint
        self.destructiveHint = destructiveHint
        self.openWorldHint = openWorldHint
    }
}

public struct McpToolModeOverride: Codable, Sendable, Equatable {
    public let title: String?

    public init(title: String? = nil) {
        self.title = title
    }
}

public struct McpToolContract: Codable, Sendable, Equatable {
    public let name: McpToolName
    public let title: String?
    public let modes: [String: McpToolModeOverride]?
    public let inputSchema: McpToolInputSchema
    public let annotations: McpToolAnnotations

    public init(
        name: McpToolName,
        title: String? = nil,
        modes: [String: McpToolModeOverride]? = nil,
        inputSchema: McpToolInputSchema,
        annotations: McpToolAnnotations
    ) {
        self.name = name
        self.title = title
        self.modes = modes
        self.inputSchema = inputSchema
        self.annotations = annotations
    }

    public func resolved(for mode: ExecMode) -> McpToolContract {
        guard let modes else {
            return self
        }
        let resolvedTitle = modes[mode.rawValue]?.title ?? title
        return McpToolContract(
            name: name,
            title: resolvedTitle,
            modes: nil,
            inputSchema: inputSchema,
            annotations: annotations
        )
    }
}

public struct McpToolsDocument: Codable, Sendable, Equatable {
    public let tools: [McpToolContract]

    public init(tools: [McpToolContract]) {
        self.tools = tools
    }
}

public enum McpToolSpec {
    public static let contracts: [McpToolContract] = [
        McpToolContract(
            name: .exec,
            modes: [
                ExecMode.shell.rawValue: McpToolModeOverride(title: "Run a shell command on the phone"),
                ExecMode.receptor.rawValue: McpToolModeOverride(title: "Run a receptor command on the phone"),
            ],
            inputSchema: McpToolInputSchema(
                type: "object",
                properties: [
                    "cmd": McpToolPropertySchema(type: "string"),
                    "timeout_s": McpToolPropertySchema(type: "integer", minimum: 1, maximum: 3600),
                    "background": McpToolPropertySchema(type: "boolean"),
                    "cwd": McpToolPropertySchema(type: "string"),
                ],
                required: ["cmd"],
                additionalProperties: false
            ),
            annotations: McpToolAnnotations(
                destructiveHint: true,
                openWorldHint: true
            )
        ),
        McpToolContract(
            name: .view,
            title: "Look at a file on the phone",
            inputSchema: McpToolInputSchema(
                type: "object",
                properties: [
                    "path": McpToolPropertySchema(type: "string"),
                    "lines": McpToolPropertySchema(type: "string"),
                    "max_px": McpToolPropertySchema(type: "integer", minimum: 64, maximum: 4096),
                    "crop": McpToolPropertySchema(type: "string"),
                ],
                required: ["path"],
                additionalProperties: false
            ),
            annotations: McpToolAnnotations(
                readOnlyHint: true,
                openWorldHint: false
            )
        ),
    ]

    public static func buildTools(mode: ExecMode) -> [McpToolContract] {
        contracts.map { $0.resolved(for: mode) }
    }
}
