import Foundation
import Testing
@testable import ReceptorCore

struct ServedDownload {
    let head: [String: JsonValue]
    let text: String
    let bytes: Data
    let hasNormalEnd: Bool
    let isCutOff: Bool

    static func serve(_ answers: FileLinkAnswers, token: String, accept: String? = nil) async throws -> ServedDownload {
        let frames = PhoneHttpFrameBox()
        let payload = PayloadBox()
        let request = GatewayInput.Request(
            id: PhoneHttpHarness.requestId, method: "GET", path: "/f/\(token)/a.txt", query: [:],
            headers: accept.map { ["accept": $0] } ?? [:], body: .text(""), call: .single
        )
        let exchange = GatewayExchange(request: request) { frame in
            switch frame {
            case .text(let text): frames.append(text)
            case .binary(let raw): payload.append(GatewayBinaryFrame.find(raw)?.payload ?? Data())
            }
        }
        var isCutOff = false
        do {
            try await answers.answerDownload(token: token, exchange: exchange)
        } catch is GatewayReplyCutOff {
            isCutOff = true
        }
        let objects = try frames.list().map { try #require(try JsonValue.parseData(Data($0.utf8)).objectValue) }
        return ServedDownload(
            head: objects.first ?? [:],
            text: objects.compactMap { $0["data"]?.stringValue }.joined(),
            bytes: payload.toData(),
            hasNormalEnd: objects.last?["t"]?.stringValue == "end",
            isCutOff: isCutOff
        )
    }
}

private final class PayloadBox: @unchecked Sendable {
    private let lock = NSLock()
    private var bytes = Data()

    func append(_ data: Data) { lock.withLock { bytes.append(data) } }
    func toData() -> Data { lock.withLock { bytes } }
}
