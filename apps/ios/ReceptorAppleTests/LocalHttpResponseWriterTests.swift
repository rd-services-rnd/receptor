import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct LocalHttpResponseWriterTests {
    @Test func responsesCarryTheirLengthAndConnection() {
        let response = PhoneHttpResponse.text(status: 404, body: "Not found", headers: ["Content-Length": "999"])

        let written = String(decoding: LocalHttpResponseWriter.build(response, keepAlive: true), as: UTF8.self)

        #expect(written == "HTTP/1.1 404 Not Found\r\ncontent-type: text/plain; charset=utf-8\r\ncontent-length: 9\r\nconnection: keep-alive\r\n\r\nNot found")
    }

    @Test func closingResponsesSaySo() {
        let written = String(decoding: LocalHttpResponseWriter.build(.empty(status: 204), keepAlive: false), as: UTF8.self)

        #expect(written == "HTTP/1.1 204 No Content\r\ncontent-length: 0\r\nconnection: close\r\n\r\n")
    }
}
