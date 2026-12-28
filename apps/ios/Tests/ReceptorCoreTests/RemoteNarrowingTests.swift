#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

private struct RelayVectorFile: Decodable {
    let publicKey: String
    let relayVector: RelayVectorItem
    let signedCases: [SignedVectorCase]
}

private struct RelayVectorItem: Decodable {
    let phoneId: String
    let seq: Int64
    let kind: String
    let ref: String
    let statement: String
    let signature: String
    let highSSignature: String
}

private struct SignedVectorCase: Decodable {
    let phoneId: String
    let seq: Int64
    let kind: String
    let ref: String
    let statement: String
    let signature: String
    let wireJson: String
}

@Suite struct RemoteNarrowingTests {
    @Test func relayGoldenVectorsAndAllFourKindsVerify() throws {
        let fixture = try VectorFiles.decode(RelayVectorFile.self, from: "relay-narrowing.json")
        let key = RelayNarrowKey.parse(fixture.publicKey)
        guard case .builtIn(let cryptoKey) = key else {
            Issue.record("Expected built-in key")
            return
        }

        let vector = fixture.relayVector
        let phone = try RelayPhoneId.parse(vector.phoneId)
        let narrowing = try RemoteNarrowing.parse(kind: vector.kind, ref: vector.ref)
        let statement = NarrowStatement.build(phoneId: phone, seq: vector.seq, narrowing: narrowing)
        #expect(String(data: statement, encoding: .utf8) == vector.statement)

        let sigData = try #require(P256Primitives.findRawSignature(vector.signature))
        #expect(key.isSignedBy(statement: statement, signature: sigData))

        let highSData = try #require(P256Primitives.findRawSignature(vector.highSSignature))
        let highSECDSA = try P256.Signing.ECDSASignature(rawRepresentation: highSData)
        #expect(cryptoKey.isValidSignature(highSECDSA, for: statement))
        #expect(!key.isSignedBy(statement: statement, signature: highSData))

        let signedVector = SignedNarrowing(seq: vector.seq, narrowing: narrowing, signature: sigData)
        #expect(
            RemoteNarrowingCheck.check(
                signed: signedVector,
                phoneId: phone,
                key: key,
                lastApplied: .noneApplied
            ) == .apply(seq: vector.seq, narrowing: narrowing)
        )

        let highSSigned = SignedNarrowing(seq: vector.seq, narrowing: narrowing, signature: highSData)
        #expect(
            RemoteNarrowingCheck.check(
                signed: highSSigned,
                phoneId: phone,
                key: key,
                lastApplied: .noneApplied
            ) == .refuse(.badSignature)
        )

        for item in fixture.signedCases {
            let itemPhone = try RelayPhoneId.parse(item.phoneId)
            let parsed = try SignedNarrowing.parse(jsonData: Data(item.wireJson.utf8))
            let expectedStatement = NarrowStatement.build(
                phoneId: itemPhone,
                seq: parsed.seq,
                narrowing: parsed.narrowing
            )
            #expect(String(data: expectedStatement, encoding: .utf8) == item.statement)
            #expect(
                RemoteNarrowingCheck.check(
                    signed: parsed,
                    phoneId: itemPhone,
                    key: key,
                    lastApplied: .noneApplied
                ) == .apply(seq: item.seq, narrowing: parsed.narrowing)
            )
        }
    }

    @Test func p256LowSBoundsRejectZeroAtOrAboveOrderAndHighS() {
        let one = [UInt8](repeating: 0, count: 31) + [1]
        let maxR = decrementBigEndian(P256Primitives.orderBytes)
        let aboveHalfS = incrementBigEndian(P256Primitives.halfOrderBytes)
        let orderMinusOne = decrementBigEndian(P256Primitives.orderBytes)

        #expect(P256Primitives.isLowSRawSignature(Data(one + one)))
        #expect(P256Primitives.isLowSRawSignature(Data(maxR + P256Primitives.halfOrderBytes)))

        let zero = [UInt8](repeating: 0, count: 32)
        let badPairs: [([UInt8], [UInt8])] = [
            (zero, one),
            (one, zero),
            (P256Primitives.orderBytes, one),
            (one, P256Primitives.orderBytes),
            (one, aboveHalfS),
            (one, orderMinusOne),
            ([UInt8](repeating: 0xff, count: 32), [UInt8](repeating: 0xff, count: 32)),
        ]
        for (r, s) in badPairs {
            #expect(!P256Primitives.isLowSRawSignature(Data(r + s)))
        }
        for size in [0, 1, 63, 65, 72] {
            #expect(!P256Primitives.isLowSRawSignature(Data(repeating: 1, count: size)))
        }
    }

    @Test func spkiValidationRejectsCompressedOffCurveHybridAndNonCanonicalBase64() throws {
        let fixture = try VectorFiles.decode(RelayVectorFile.self, from: "relay-narrowing.json")
        #expect(RelayNarrowKey.parse("") == .notBuiltIn)

        let spki = try #require(Data(base64Encoded: fixture.publicKey))
        let spkiBytes = Array(spki)
        let x = Array(spkiBytes[27..<59])
        let compressedHeader: [UInt8] = [
            0x30, 0x39, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86,
            0x48, 0xce, 0x3d, 0x02, 0x01, 0x06, 0x08, 0x2a,
            0x86, 0x48, 0xce, 0x3d, 0x03, 0x01, 0x07, 0x03,
            0x22, 0x00,
        ]
        let parityByte = UInt8(2 + (spkiBytes[spkiBytes.count - 1] & 1))
        let compressed = Data(compressedHeader + [parityByte] + x).base64EncodedString()

        var offCurveBytes = spkiBytes
        offCurveBytes[offCurveBytes.count - 1] ^= 1
        let offCurve = Data(offCurveBytes).base64EncodedString()

        var hybridBytes = spkiBytes
        hybridBytes[26] = 0x06
        let hybrid = Data(hybridBytes).base64EncodedString()

        let infinityBytes = Array(spkiBytes[0..<27]) + [UInt8](repeating: 0, count: 64)
        let infinity = Data(infinityBytes).base64EncodedString()

        let badTexts = [
            " ",
            "not a key",
            compressed,
            offCurve,
            hybrid,
            infinity,
            String(fixture.publicKey.dropFirst(4)),
            fixture.publicKey + "\n",
            String(fixture.publicKey.dropLast(2)),
            fixture.publicKey.replacingOccurrences(of: "w==", with: "x=="),
            fixture.publicKey.replacingOccurrences(of: "MFkwEwYHKoZIzj0CAQYI", with: "MFkwEwYHKoZIzj0CAQYJ"),
        ]
        for text in badTexts {
            #expect(RelayNarrowKey.parse(text) == .unreadable, "Expected unreadable for: \(text)")
        }
    }

    @Test func narrowingCheckEnforcesKeyOrderSequenceAndMovedSignatures() throws {
        let fixture = try VectorFiles.decode(RelayVectorFile.self, from: "relay-narrowing.json")
        let key = RelayNarrowKey.parse(fixture.publicKey)
        let otherKeyPair = P256.Signing.PrivateKey()
        let otherKey = RelayNarrowKey.builtIn(otherKeyPair.publicKey)

        let vector = fixture.relayVector
        let phone = try RelayPhoneId.parse(vector.phoneId)
        let otherPhone = try RelayPhoneId.parse("ba9876543210")
        let narrowing = try RemoteNarrowing.parse(kind: vector.kind, ref: vector.ref)
        let signature = try #require(P256Primitives.findRawSignature(vector.signature))
        let signed = SignedNarrowing(seq: vector.seq, narrowing: narrowing, signature: signature)

        #expect(
            RemoteNarrowingCheck.check(signed: signed, phoneId: phone, key: .notBuiltIn, lastApplied: .noneApplied)
                == .refuse(.noKeyBuiltIn)
        )
        #expect(
            RemoteNarrowingCheck.check(signed: signed, phoneId: phone, key: .unreadable, lastApplied: .noneApplied)
                == .refuse(.keyUnreadable)
        )
        #expect(
            RemoteNarrowingCheck.check(signed: signed, phoneId: phone, key: .noVerifier, lastApplied: .noneApplied)
                == .refuse(.noVerifier)
        )
        #expect(
            RemoteNarrowingCheck.check(signed: signed, phoneId: phone, key: otherKey, lastApplied: .noneApplied)
                == .refuse(.badSignature)
        )
        #expect(
            RemoteNarrowingCheck.check(signed: signed, phoneId: otherPhone, key: key, lastApplied: .noneApplied)
                == .refuse(.badSignature)
        )
        #expect(
            RemoteNarrowingCheck.check(
                signed: SignedNarrowing(seq: vector.seq + 1, narrowing: narrowing, signature: signature),
                phoneId: phone,
                key: key,
                lastApplied: .noneApplied
            ) == .refuse(.badSignature)
        )
        #expect(
            RemoteNarrowingCheck.check(
                signed: SignedNarrowing(seq: vector.seq, narrowing: .disconnectAll, signature: signature),
                phoneId: phone,
                key: key,
                lastApplied: .noneApplied
            ) == .refuse(.badSignature)
        )
        #expect(
            RemoteNarrowingCheck.check(signed: signed, phoneId: phone, key: key, lastApplied: .applied(vector.seq))
                == .refuse(.notNewer)
        )
        #expect(
            RemoteNarrowingCheck.check(signed: signed, phoneId: phone, key: key, lastApplied: .applied(vector.seq + 1))
                == .refuse(.notNewer)
        )
        #expect(
            RemoteNarrowingCheck.check(signed: signed, phoneId: phone, key: key, lastApplied: .unreadable)
                == .refuse(.storedSeqUnreadable)
        )
    }

    private func incrementBigEndian(_ bytes: [UInt8]) -> [UInt8] {
        var out = bytes
        for index in stride(from: out.count - 1, through: 0, by: -1) {
            out[index] &+= 1
            if out[index] != 0 {
                break
            }
        }
        return out
    }

    private func decrementBigEndian(_ bytes: [UInt8]) -> [UInt8] {
        var out = bytes
        for index in stride(from: out.count - 1, through: 0, by: -1) {
            let previous = out[index]
            out[index] &-= 1
            if previous != 0 {
                break
            }
        }
        return out
    }
}
