import Foundation

public protocol DeviceTransferClient: Sendable {
    func bind(
        origin: String,
        url: String,
        device: DeviceSet.Handle,
        proof: DeviceTransfer.Proof
    ) async throws -> DeviceTransfer.Link
    func fetch<Saved: Sendable>(
        _ link: DeviceTransfer.Link,
        proof: DeviceTransfer.Proof,
        save: @Sendable (DeviceTransfer.FileInfo, URL) async throws -> Saved
    ) async throws -> Saved
}
