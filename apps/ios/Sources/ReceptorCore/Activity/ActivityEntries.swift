import Foundation

public enum ActivityEntries {
    private struct Send: Hashable {
        let actor: String
        let fileName: String
    }

    public static func listShown(_ entries: [AuditEntry]) -> [AuditEntry] {
        let oldestFirst = entries.sorted { $0.seq < $1.seq }
        let hiddenSeqs = listRepeatedFetches(oldestFirst).union(listCutOffStarts(oldestFirst))
        return entries.filter { !hiddenSeqs.contains($0.seq) }
    }

    public static func isAnswer(_ entry: AuditEntry) -> Bool {
        guard entry.outcome == AuditLog.okOutcome, entry.action == OwnerAuditAction.cmd.key,
              let command = IosCommand.find(line: entry.detail) else {
            return false
        }
        return command.tier != .metadata
    }

    private static func listRepeatedFetches(_ oldestFirst: [AuditEntry]) -> Set<Int64> {
        var unmatchedFetches: [String: Int] = [:]
        var hiddenSeqs: Set<Int64> = []
        for entry in oldestFirst {
            if entry.action == OwnerAuditAction.filesFetch.key {
                unmatchedFetches[entry.actor, default: 0] += 1
            } else if isFilesFetchCommand(entry), let count = unmatchedFetches[entry.actor], count > 0 {
                unmatchedFetches[entry.actor] = count - 1
                hiddenSeqs.insert(entry.seq)
            }
        }
        return hiddenSeqs
    }

    private static func listCutOffStarts(_ oldestFirst: [AuditEntry]) -> Set<Int64> {
        var startedSeqs: [Send: [Int64]] = [:]
        var hiddenSeqs: Set<Int64> = []
        for entry in oldestFirst where entry.action == OwnerAuditAction.filesDownload.key {
            let send = Send(actor: entry.actor, fileName: entry.detail)
            if entry.outcome == AuditLog.okOutcome {
                startedSeqs[send, default: []].append(entry.seq)
            } else if let started = startedSeqs[send]?.popLast() {
                hiddenSeqs.insert(started)
            }
        }
        return hiddenSeqs
    }

    private static func isFilesFetchCommand(_ entry: AuditEntry) -> Bool {
        entry.action == OwnerAuditAction.cmd.key && IosCommand.find(line: entry.detail) == .filesFetch
    }
}
