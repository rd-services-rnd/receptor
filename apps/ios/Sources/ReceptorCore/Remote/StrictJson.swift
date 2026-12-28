import Foundation

enum StrictJsonError: Error, Equatable {
    case invalidJson
}

enum StrictJsonValue: Equatable {
    case object([String: StrictJsonValue])
    case array([StrictJsonValue])
    case string(String)
    case number(String)
    case bool(Bool)
    case null
}

enum StrictJson {
    static func parseObject(_ data: Data) throws -> [String: StrictJsonValue] {
        guard let text = String(data: data, encoding: .utf8) else {
            throw StrictJsonError.invalidJson
        }
        var parser = Parser(bytes: Array(text.utf8))
        parser.skipWhitespace()
        let object = try parser.readObject(depth: 1)
        parser.skipWhitespace()
        guard parser.at == parser.bytes.count else {
            throw StrictJsonError.invalidJson
        }
        return object
    }

    private struct Parser {
        let bytes: [UInt8]
        var at: Int = 0

        mutating func skipWhitespace() {
            while at < bytes.count {
                switch bytes[at] {
                case 0x20, 0x09, 0x0a, 0x0d:
                    at += 1
                default:
                    return
                }
            }
        }

        mutating func readValue(insideDepth outer: Int) throws -> StrictJsonValue {
            skipWhitespace()
            guard at < bytes.count else {
                throw StrictJsonError.invalidJson
            }
            switch bytes[at] {
            case 0x7b:
                return .object(try readObject(depth: outer + 1))
            case 0x5b:
                return .array(try readArray(depth: outer + 1))
            case 0x22:
                return .string(try readString())
            case 0x74:
                try expectLiteral("true")
                return .bool(true)
            case 0x66:
                try expectLiteral("false")
                return .bool(false)
            case 0x6e:
                try expectLiteral("null")
                return .null
            case 0x2d, 0x30...0x39:
                return .number(try readNumber())
            default:
                throw StrictJsonError.invalidJson
            }
        }

        mutating func readObject(depth: Int) throws -> [String: StrictJsonValue] {
            guard depth <= JsonValue.maxDepth else {
                throw StrictJsonError.invalidJson
            }
            try expectByte(0x7b)
            skipWhitespace()
            var object: [String: StrictJsonValue] = [:]
            if at < bytes.count && bytes[at] == 0x7d {
                at += 1
                return object
            }
            while true {
                skipWhitespace()
                let key = try readString()
                if object[key] != nil {
                    throw StrictJsonError.invalidJson
                }
                skipWhitespace()
                try expectByte(0x3a)
                let value = try readValue(insideDepth: depth)
                object[key] = value
                skipWhitespace()
                guard at < bytes.count else {
                    throw StrictJsonError.invalidJson
                }
                if bytes[at] == 0x7d {
                    at += 1
                    return object
                }
                try expectByte(0x2c)
            }
        }

        private mutating func readArray(depth: Int) throws -> [StrictJsonValue] {
            guard depth <= JsonValue.maxDepth else {
                throw StrictJsonError.invalidJson
            }
            try expectByte(0x5b)
            skipWhitespace()
            var items: [StrictJsonValue] = []
            if at < bytes.count && bytes[at] == 0x5d {
                at += 1
                return items
            }
            while true {
                items.append(try readValue(insideDepth: depth))
                skipWhitespace()
                guard at < bytes.count else {
                    throw StrictJsonError.invalidJson
                }
                if bytes[at] == 0x5d {
                    at += 1
                    return items
                }
                try expectByte(0x2c)
            }
        }

        private mutating func readString() throws -> String {
            try expectByte(0x22)
            var out: [UInt8] = []
            while at < bytes.count {
                let byte = bytes[at]
                if byte == 0x22 {
                    at += 1
                    guard let decoded = String(bytes: out, encoding: .utf8) else {
                        throw StrictJsonError.invalidJson
                    }
                    return decoded
                }
                if byte < 0x20 {
                    throw StrictJsonError.invalidJson
                }
                if byte == 0x5c {
                    at += 1
                    try readEscape(into: &out)
                    continue
                }
                out.append(byte)
                at += 1
            }
            throw StrictJsonError.invalidJson
        }

        private mutating func readEscape(into out: inout [UInt8]) throws {
            guard at < bytes.count else {
                throw StrictJsonError.invalidJson
            }
            let escaped = bytes[at]
            at += 1
            switch escaped {
            case 0x22, 0x5c, 0x2f:
                out.append(escaped)
            case 0x62:
                out.append(0x08)
            case 0x66:
                out.append(0x0c)
            case 0x6e:
                out.append(0x0a)
            case 0x72:
                out.append(0x0d)
            case 0x74:
                out.append(0x09)
            case 0x75:
                let unit = try readHexCodeUnit()
                let scalar: Unicode.Scalar
                if unit >= 0xd800 && unit <= 0xdbff {
                    try expectLiteral("\\u")
                    let low = try readHexCodeUnit()
                    guard low >= 0xdc00 && low <= 0xdfff else {
                        throw StrictJsonError.invalidJson
                    }
                    let combined = 0x10000 + ((UInt32(unit) - 0xd800) << 10) + (UInt32(low) - 0xdc00)
                    guard let decoded = Unicode.Scalar(combined) else {
                        throw StrictJsonError.invalidJson
                    }
                    scalar = decoded
                } else {
                    guard let decoded = Unicode.Scalar(unit) else {
                        throw StrictJsonError.invalidJson
                    }
                    scalar = decoded
                }
                out.append(contentsOf: scalar.utf8)
            default:
                throw StrictJsonError.invalidJson
            }
        }

        private mutating func readHexCodeUnit() throws -> UInt16 {
            guard at + 4 <= bytes.count else {
                throw StrictJsonError.invalidJson
            }
            var value: UInt16 = 0
            for index in at..<(at + 4) {
                let nibble = try hexValue(bytes[index])
                value = (value << 4) | UInt16(nibble)
            }
            at += 4
            return value
        }

        private func hexValue(_ byte: UInt8) throws -> UInt8 {
            switch byte {
            case 0x30...0x39:
                return byte - 0x30
            case 0x41...0x46:
                return byte - 0x41 + 10
            case 0x61...0x66:
                return byte - 0x61 + 10
            default:
                throw StrictJsonError.invalidJson
            }
        }

        private mutating func readNumber() throws -> String {
            let start = at
            if at < bytes.count && bytes[at] == 0x2d {
                at += 1
            }
            guard at < bytes.count else {
                throw StrictJsonError.invalidJson
            }
            if bytes[at] == 0x30 {
                at += 1
            } else if bytes[at] >= 0x31 && bytes[at] <= 0x39 {
                at += 1
                while at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 {
                    at += 1
                }
            } else {
                throw StrictJsonError.invalidJson
            }
            if at < bytes.count && bytes[at] == 0x2e {
                at += 1
                guard at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 else {
                    throw StrictJsonError.invalidJson
                }
                while at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 {
                    at += 1
                }
            }
            if at < bytes.count && (bytes[at] == 0x65 || bytes[at] == 0x45) {
                at += 1
                if at < bytes.count && (bytes[at] == 0x2b || bytes[at] == 0x2d) {
                    at += 1
                }
                guard at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 else {
                    throw StrictJsonError.invalidJson
                }
                while at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 {
                    at += 1
                }
            }
            return String(bytes: bytes[start..<at], encoding: .utf8) ?? ""
        }

        private mutating func expectByte(_ expected: UInt8) throws {
            guard at < bytes.count && bytes[at] == expected else {
                throw StrictJsonError.invalidJson
            }
            at += 1
        }

        private mutating func expectLiteral(_ literal: String) throws {
            let expected = Array(literal.utf8)
            guard at + expected.count <= bytes.count else {
                throw StrictJsonError.invalidJson
            }
            for index in 0..<expected.count {
                if bytes[at + index] != expected[index] {
                    throw StrictJsonError.invalidJson
                }
            }
            at += expected.count
        }
    }
}
