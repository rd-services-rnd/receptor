import Foundation
import Observation
import ReceptorCore

enum ShownLink: Equatable {
    case url(String)
    case notProven(OwnerProof)
    case offline
    case ended
}

@MainActor
@Observable
final class ActivityItemsModel {
    @ObservationIgnored let owner: OwnerModel
    @ObservationIgnored private let references: ActivityReferences
    @ObservationIgnored private let links: FileLinks
    @ObservationIgnored private let downloads: RunningDownloads
    @ObservationIgnored private let reader: ActivityItemReader
    @ObservationIgnored private let findAddress: @Sendable () async -> FileLinkAddress?

    init(
        references: ActivityReferences,
        links: FileLinks,
        downloads: RunningDownloads,
        reader: ActivityItemReader,
        owner: OwnerModel,
        findAddress: @escaping @Sendable () async -> FileLinkAddress?
    ) {
        self.references = references
        self.links = links
        self.downloads = downloads
        self.reader = reader
        self.owner = owner
        self.findAddress = findAddress
    }

    func findEntry(seq: Int64) -> ActivityEntryItems? {
        references.findEntry(seq: seq)
    }

    func listReadings(_ entry: ActivityEntryItems) async -> [ActivityItemReading] {
        let agentName = owner.findAgentName(actor: entry.connectionId) ?? ActivityLine.goneAgentName
        var readings: [ActivityItemReading] = []
        for item in entry.items {
            readings.append(await reader.read(item, connectionId: entry.connectionId, agentName: agentName))
        }
        return readings
    }

    func openPreview(_ opening: ActivityItemOpening, connectionId: String) async -> ActivityPreview? {
        await reader.openPreview(opening, connectionId: connectionId)
    }

    func findState(_ link: ActivityLink, nowMs: Int64) -> ActivityLinkState {
        .find(link, isLive: links.isLive(id: link.id, connectionId: link.connectionId), nowMs: nowMs)
    }

    func buildText(_ link: ActivityLink, state: ActivityLinkState, nowMs: Int64) -> ActivityLinkText {
        .build(link, state: state, nowMs: nowMs, time: reader.time)
    }

    func show(_ link: ActivityLink) async -> ShownLink {
        let outcome = await owner.biometric.ask(reason: OwnerReasons.showLink)
        guard outcome == .approved else {
            return .notProven(.notProven(outcome))
        }
        guard let address = await findAddress() else {
            return .offline
        }
        guard let url = links.findUrl(id: link.id, connectionId: link.connectionId, address: address) else {
            owner.refresh()
            return .ended
        }
        return .url(url)
    }

    func end(_ link: ActivityLink) -> Bool {
        defer { owner.refresh() }
        do {
            let count = try links.revoke(.id(prefix: link.id), connectionId: link.connectionId, by: .owner)
            guard count > 0 else {
                return true
            }
        } catch {
            AppLog.record(.activityLinkNotEnded)
            return false
        }
        downloads.stop { $0.id == link.id && $0.connectionId == link.connectionId }
        owner.audit.record(
            actor: OwnerAuditAction.ownerActor,
            action: OwnerAuditAction.filesEnded.key,
            detail: owner.findAgent(link.connectionId)?.savedName ?? ActivityLine.goneAgentName
        )
        return true
    }
}
