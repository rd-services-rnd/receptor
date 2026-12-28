import Foundation
@testable import ReceptorCore

struct RelayEnrolTestVector: Decodable {
    let verifier: String
    let challenge: String
    let grant: String
    let account: String
    let statement: String
    let signature: String
    let address: String

    static func load() throws -> RelayEnrolTestVector {
        try VectorFiles.decode(RelayEnrolTestVector.self, from: "relay-enrol.json")
    }

    static func loadRelayPublicKey() throws -> String {
        try VectorFiles.decode(RelayNarrowVectorHead.self, from: relayNarrowingFile).publicKey
    }

    static func loadRelayNarrowVector() throws -> RelayNarrowVectorHead.Narrow {
        try VectorFiles.decode(RelayNarrowVectorHead.self, from: relayNarrowingFile).relayVector
    }

    private static let relayNarrowingFile = "relay-narrowing.json"
}

struct RelayNarrowVectorHead: Decodable {
    struct Narrow: Decodable {
        let phoneId: String
        let seq: Int64
        let kind: String
        let ref: String
        let statement: String
    }

    let publicKey: String
    let relayVector: Narrow
}
