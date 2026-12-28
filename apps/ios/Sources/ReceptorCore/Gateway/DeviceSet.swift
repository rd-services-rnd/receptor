import Foundation
import ReceptorProtocol

public enum DeviceSet {
    public static let supportHeader = DeviceSetsConstants.supportHeader
    public static let version = "1"
    public static let readOnHeader = DeviceSetsConstants.taintHeader
    public static let readUntrustedField = DeviceSetsConstants.endField
    public static let headers: Set<String> = [DeviceSetsConstants.approvalHeader, supportHeader, readOnHeader, DeviceTransfer.proofHeader]

    public enum Call: Sendable, Equatable {
        case single
        case member(source: Handle?, proof: DeviceTransfer.Proof?)
    }

    public struct Handle: Sendable, Equatable, Hashable {
        public static let reservedName = "all"

        public let value: String

        private init(value: String) {
            self.value = value
        }

        public static func find(_ value: String) -> Handle? {
            guard value.count <= PhoneSocketHeaders.deviceNameMaxChars,
                  value != reservedName,
                  isWellFormed(value) else {
                return nil
            }
            return Handle(value: value)
        }

        private static func isWellFormed(_ value: String) -> Bool {
            let groups = value.split(separator: "-", omittingEmptySubsequences: false)
            return groups.allSatisfy { group in
                !group.isEmpty && group.unicodeScalars.allSatisfy(isLowerLetterOrDigit)
            }
        }

        private static func isLowerLetterOrDigit(_ scalar: Unicode.Scalar) -> Bool {
            ("a"..."z").contains(scalar) || ("0"..."9").contains(scalar)
        }
    }
}

extension DeviceSet.Call {
    public static func parse(headers: [String: String]) throws -> DeviceSet.Call {
        let support = headers[DeviceSet.supportHeader]
        let source = headers[DeviceSet.readOnHeader]
        let proof = headers[DeviceTransfer.proofHeader]
        guard let support else {
            guard source == nil, proof == nil else {
                throw DeviceSetHeaderError.withoutSupport
            }
            return .single
        }
        guard support == DeviceSet.version else {
            throw DeviceSetHeaderError.unsupportedVersion
        }
        return .member(source: try source.map(parseHandle), proof: try proof.map(parseProof))
    }

    private static func parseHandle(_ text: String) throws -> DeviceSet.Handle {
        guard let handle = DeviceSet.Handle.find(text) else {
            throw DeviceSetHeaderError.badHandle
        }
        return handle
    }

    private static func parseProof(_ text: String) throws -> DeviceTransfer.Proof {
        guard let proof = DeviceTransfer.Proof.find(text) else {
            throw DeviceSetHeaderError.badProof
        }
        return proof
    }
}

public enum DeviceSetHeaderError: Error, Sendable, Equatable {
    case withoutSupport
    case unsupportedVersion
    case badHandle
    case badProof
}
