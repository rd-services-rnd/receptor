import Foundation
import Testing
@testable import ReceptorProtocol

@Suite("Protocol MCP tools")
struct ProtocolMcpToolsTests {
    @Test("MCP tool contracts match mcp-tools.json")
    func contractsMatchProtocolFile() throws {
        let document = try ProtocolFiles.decode(McpToolsDocument.self, from: "mcp-tools.json")
        #expect(McpToolSpec.contracts == document.tools)
        #expect(McpToolName.allCases.map(\.rawValue) == document.tools.map(\.name.rawValue))
        for name in McpToolName.allCases {
            #expect(McpToolName.find(name.rawValue) == name)
        }
        for mode in ExecMode.allCases {
            #expect(ExecMode.find(mode.rawValue) == mode)
        }
        #expect(McpToolName.find("") == nil)
        #expect(ExecMode.find("") == nil)
    }

    @Test("Each exec mode resolves tool titles without overlapping top-level facts")
    func resolvedToolsMatchProtocolFilePerExecMode() throws {
        let document = try ProtocolFiles.decode(McpToolsDocument.self, from: "mcp-tools.json")
        for tool in document.tools {
            if let modes = tool.modes {
                #expect(tool.title == nil)
                #expect(Set(modes.keys) == Set(ExecMode.allCases.map(\.rawValue)))
            } else {
                #expect(tool.title != nil)
            }
        }
        for mode in ExecMode.allCases {
            let expected = try document.tools.map { tool in
                guard let modes = tool.modes else {
                    return tool
                }
                let override = try #require(modes[mode.rawValue])
                return McpToolContract(
                    name: tool.name,
                    title: override.title,
                    modes: nil,
                    inputSchema: tool.inputSchema,
                    annotations: tool.annotations
                )
            }
            let built = McpToolSpec.buildTools(mode: mode)
            #expect(built == expected)
            for tool in built {
                #expect(tool.title != nil)
                #expect(tool.modes == nil)
            }
        }
    }
}
