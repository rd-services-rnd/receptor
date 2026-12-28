import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct LocalHttpParserTests {
    private func parse(_ text: String) -> LocalHttpParse {
        LocalHttpParser.parse(Data(text.utf8))
    }

    @Test func aWholeRequestParsesWithLowercasedHeaders() {
        let raw = "POST /mcp?x=1 HTTP/1.1\r\nHost: 127.0.0.1:8765\r\nContent-Length: 2\r\nX-Thing:  a b \r\n\r\n{}"

        let parsed = parse(raw)

        let expected = LocalHttpMessage(
            method: "POST",
            target: "/mcp?x=1",
            headers: ["host": "127.0.0.1:8765", "content-length": "2", "x-thing": "a b"],
            body: Data("{}".utf8)
        )
        #expect(parsed == .message(expected, consumedBytes: raw.utf8.count))
    }

    @Test func aPartialHeadOrBodyNeedsMore() {
        #expect(parse("GET / HTTP/1.1\r\nHost: a") == .needMore)
        #expect(parse("POST /mcp HTTP/1.1\r\nContent-Length: 5\r\n\r\nab") == .needMore)
    }

    @Test func pipelinedRequestsConsumeOnlyTheFirst() {
        let first = "GET / HTTP/1.1\r\nHost: a\r\n\r\n"
        let parsed = parse(first + "GET /health HTTP/1.1\r\n\r\n")

        guard case .message(let message, let consumedBytes) = parsed else {
            Issue.record("expected a message")
            return
        }
        #expect(message.target == "/")
        #expect(consumedBytes == first.utf8.count)
    }

    @Test func connectionCloseIsSeen() {
        guard case .message(let message, _) = parse("GET / HTTP/1.1\r\nConnection: Close\r\n\r\n") else {
            Issue.record("expected a message")
            return
        }
        #expect(message.wantsClose)
    }

    @Test func malformedRequestsAreRejected() {
        let badRequest = LocalHttpParse.reject(status: 400, text: "Bad request")
        #expect(parse("GARBAGE\r\n\r\n") == badRequest)
        #expect(parse("GET / FTP/1.0\r\n\r\n") == badRequest)
        #expect(parse("GET / HTTP/1.1\r\nNoColon\r\n\r\n") == badRequest)
        #expect(parse("GET / HTTP/1.1\r\nContent-Length: -1\r\n\r\n") == badRequest)
        #expect(parse("POST / HTTP/1.1\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\n") == badRequest)
    }

    @Test func chunkedBodiesNeedALength() {
        #expect(parse("POST /mcp HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n") == .reject(status: 411, text: "Send a Content-Length"))
    }

    @Test func bodiesWithoutAuthorizationAreKeptSmall() {
        let unsigned = LocalHttpParser.maxUnsignedBodyBytes + 1
        #expect(parse("POST /mcp HTTP/1.1\r\nContent-Length: \(unsigned)\r\n\r\n") == .reject(status: 413, text: "Too large"))
        #expect(parse("POST /mcp HTTP/1.1\r\nAuthorization: Bearer t\r\nContent-Length: \(unsigned)\r\n\r\n") == .needMore)
    }

    @Test func oversizedBodiesAndHeadsAreRefusedBeforeReading() {
        let tooLong = LocalHttpParser.maxBodyBytes + 1
        #expect(parse("POST /mcp HTTP/1.1\r\nAuthorization: Bearer t\r\nContent-Length: \(tooLong)\r\n\r\n") == .reject(status: 413, text: "Too large"))
        let hugeHead = "GET / HTTP/1.1\r\nX: " + String(repeating: "a", count: LocalHttpParser.maxHeadBytes)
        #expect(parse(hugeHead) == .reject(status: 431, text: "Headers too large"))
    }
}
