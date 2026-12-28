import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

@Suite struct McpJsonValueTests {
    @Test func codableDecodesBoolBeforeIntAndRoundTripsAllCases() throws {
        let raw = Data("""
        {"flag":true,"other":false,"zero":0,"one":1,"big":9000000000,"frac":1.5,"text":"a/b","empty":null,"arr":[1,true,"x"],"obj":{"k":"v"}}
        """.utf8)
        let decoded = try JSONDecoder().decode(JsonValue.self, from: raw)
        #expect(decoded["flag"] == .bool(true))
        #expect(decoded["other"] == .bool(false))
        #expect(decoded["flag"]?.boolValue == true)
        #expect(decoded["flag"]?.intValue == nil)
        #expect(decoded["zero"] == .int(0))
        #expect(decoded["one"] == .int(1))
        #expect(decoded["big"]?.int64Value == 9_000_000_000)
        #expect(decoded["frac"] == .double(1.5))
        #expect(decoded["text"]?.stringValue == "a/b")
        #expect(decoded["empty"] == .null)
        #expect(decoded["arr"]?.arrayValue == [.int(1), .bool(true), .string("x")])
        #expect(decoded["obj"]?.objectValue == ["k": .string("v")])

        let encoded = try JSONEncoder().encode(decoded)
        let reparsed = try JsonValue.parseData(encoded)
        #expect(reparsed == decoded)
    }

    @Test func strictParserAcceptsTopLevelValuesAndRejectsMalformedJson() throws {
        #expect(try JsonValue.parseData(Data("[]".utf8)) == .array([]))
        #expect(try JsonValue.parseData(Data("null".utf8)) == .null)
        #expect(try JsonValue.parseData(Data("true".utf8)) == .bool(true))
        #expect(try JsonValue.parseData(Data("-42".utf8)) == .int(-42))
        #expect(try JsonValue.parseData(Data("1e2".utf8)) == .double(100))
        #expect(try JsonValue.parseData(Data("\"\\uD83D\\uDE00\"".utf8)) == .string("😀"))

        let compact = try JsonValue.object([
            "url": .string("https://receptor.sh/a/b"),
            "ctrl": .string("a\nb\u{0001}c"),
        ]).toJsonData()
        let text = String(decoding: compact, as: UTF8.self)
        #expect(text == "{\"ctrl\":\"a\\nb\\u0001c\",\"url\":\"https://receptor.sh/a/b\"}")

        let invalid = [
            "",
            "{}",
            "{\"a\":1,\"a\":2}",
            "{\"a\":1,}",
            "[1,]",
            "01",
            "\"bad\nline\"",
            "\"\\uD800\"",
            "{\"a\":1} trailing",
        ].dropFirst(2)
        for bad in invalid {
            #expect(throws: JsonValueError.invalidJson) {
                try JsonValue.parseData(Data(bad.utf8))
            }
        }
        #expect(throws: JsonValueError.invalidJson) {
            try JsonValue.parseData(Data())
        }
        #expect(throws: JsonValueError.nonFiniteNumber) {
            try JsonValue.double(.infinity).toJsonData()
        }
    }

    @Test func principalRoundTripsCodable() throws {
        let principal = Principal(
            connectionId: "conn-1",
            clientId: "client-1",
            clientName: "Claude",
            grant: "grant-1",
            execMode: .receptor
        )
        let data = try JSONEncoder().encode(principal)
        let decoded = try JSONDecoder().decode(Principal.self, from: data)
        #expect(decoded == principal)
    }
}
