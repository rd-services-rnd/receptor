import Foundation

struct AgentReply {
    let exitCode: Int
    let output: String

    var isOk: Bool {
        exitCode == 0
    }
}

final class PendingReply: @unchecked Sendable {
    private let lock = NSLock()
    private var stored: Result<AgentReply, Error>?

    var isDone: Bool {
        lock.withLock { stored != nil }
    }

    func finish(_ result: Result<AgentReply, Error>) {
        lock.withLock { stored = result }
    }

    func waitForReply(timeoutSeconds: TimeInterval = 30) throws -> AgentReply {
        let deadline = Date().addingTimeInterval(timeoutSeconds)
        while Date() < deadline {
            if let result = lock.withLock({ stored }) {
                return try result.get()
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        throw AgentClientError.noReply
    }
}

enum AgentClientError: Error {
    case noReply
    case badReply(status: Int, body: String)
}

struct AgentClient {
    static let requestTimeoutSeconds: TimeInterval = 90

    let address: URL
    let token: String

    func begin(_ command: String) -> PendingReply {
        let pending = PendingReply()
        URLSession.shared.dataTask(with: buildRequest(command)) { data, response, error in
            if let error {
                pending.finish(.failure(error))
                return
            }
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            pending.finish(Result { try Self.parseReply(data ?? Data(), status: status) })
        }.resume()
        return pending
    }

    func waitUntilReady(timeoutSeconds: TimeInterval = 30) throws {
        let deadline = Date().addingTimeInterval(timeoutSeconds)
        var last: Error = AgentClientError.noReply
        while Date() < deadline {
            do {
                _ = try begin("receptor status").waitForReply(timeoutSeconds: 5)
                return
            } catch {
                last = error
                RunLoop.current.run(until: Date().addingTimeInterval(0.5))
            }
        }
        throw last
    }

    private func buildRequest(_ command: String) -> URLRequest {
        let body: [String: Any] = [
            "jsonrpc": "2.0",
            "id": 1,
            "method": "tools/call",
            "params": ["name": "exec", "arguments": ["cmd": command]],
        ]
        var request = URLRequest(url: address, timeoutInterval: Self.requestTimeoutSeconds)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.httpBody = try? JSONSerialization.data(withJSONObject: body)
        return request
    }

    static func parseReply(_ data: Data, status: Int) throws -> AgentReply {
        guard status == 200,
              let reply = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let result = reply["result"] as? [String: Any],
              let structured = result["structuredContent"] as? [String: Any],
              let exitCode = structured["exit_code"] as? Int,
              let output = structured["output"] as? String else {
            throw AgentClientError.badReply(status: status, body: String(decoding: data, as: UTF8.self))
        }
        return AgentReply(exitCode: exitCode, output: output)
    }
}
