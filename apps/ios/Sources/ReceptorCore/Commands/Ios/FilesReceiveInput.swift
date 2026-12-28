import Foundation
import ReceptorProtocol

public struct FilesReceiveInput: Sendable, Equatable {
    public static let toOption = "to"
    public static let maxMegabytesOption = "max-mb"
    static let defaultMaxMegabytes = 500
    static let megabytesRange = 1...4000

    public let folder: String
    public let ttlMs: Int64
    public let maxBytes: Int64

    public static func parse(_ call: IosCommandCall) throws -> FilesReceiveInput {
        let folder = try FilesFetchInput.parseFolder(call.args.findOpt(toOption) ?? FilesFetchInput.defaultFolder)
        let megabytes = try call.args.findInt(maxMegabytesOption) ?? defaultMaxMegabytes
        let allowed = min(max(megabytes, megabytesRange.lowerBound), megabytesRange.upperBound)
        return FilesReceiveInput(
            folder: folder,
            ttlMs: try FilesShareInput.parseTtlMs(call.args),
            maxBytes: min(Int64(allowed) * UploadLimit.bytesPerMegabyte, UploadLimit.gatewayBytes)
        )
    }
}

public enum UploadLimit {
    public static let bytesPerMegabyte: Int64 = 1_000_000
    static let gatewayBytes = GatewayBodyLimit.gatewayUpload.maxBytes
    private static let megabytesPlaceholder = "{mb}"

    public static let note = GatewayConstants.uploadLimitText.replacingOccurrences(
        of: megabytesPlaceholder,
        with: toMegabytes(gatewayBytes)
    )

    static func toMegabytes(_ bytes: Int64) -> String {
        String(bytes / bytesPerMegabyte)
    }
}
