import Foundation

public struct HealthReads: Sendable {
    static let defaultSinceMs = HealthTimes.msPerDay

    private let source: any HealthReading
    private let time: HealthTimes
    private let ownerName: String

    public init(source: any HealthReading, time: HealthTimes, ownerName: String) {
        self.source = source
        self.time = time
        self.ownerName = ownerName
    }

    public func buildReply(_ call: IosCommandCall, limit: Int) async throws -> HealthReply {
        do {
            switch call.command {
            case .healthTypes:
                try await HealthAccessCheck.requireAsked(source, ownerName: ownerName)
                return try await buildTypes()
            case .healthDaily:
                let daily = HealthDaily(source: source, time: time)
                try await HealthAccessCheck.requireAsked(source, ownerName: ownerName)
                return try await daily.buildReply(call.args)
            case .healthSummary:
                let request = try HealthSummaryRequest.parse(call.args)
                try await HealthAccessCheck.requireAsked(source, ownerName: ownerName)
                return try await HealthSummaryReply(source: source, time: time).build(request)
            default:
                return try await buildRecords(call.args, limit: limit)
            }
        } catch {
            throw HealthAccessCheck.toFailure(error, ownerName: ownerName)
        }
    }

    public func getSummary(_ call: IosCommandCall) async throws -> HealthSummary {
        do {
            let request = try HealthSummaryRequest.parseOne(call.args)
            try await HealthAccessCheck.requireAsked(source, ownerName: ownerName)
            return try await HealthSummaryReply(source: source, time: time).getSummary(request)
        } catch {
            throw HealthAccessCheck.toFailure(error, ownerName: ownerName)
        }
    }

    private func buildTypes() async throws -> HealthReply {
        let earliest = try await source.listEarliestShared()
        let rows = HealthType.allCases.map { type in
            HealthRow([
                "type": .string(type.key),
                "asked": .bool(true),
                "writable": .bool(type.isWritable),
                "read_with": .string(type.hasRecords ? IosCommand.healthRead.name : IosCommand.healthDaily.name),
                "daily": .bool(type.daily != nil),
                "measure": type.measure.map(JsonValue.string),
                "shared_from": earliest[type].map { .string(time.format($0)) },
            ])
        }
        return HealthReply(rows: rows, empty: "", note: "iOS doesn't tell Receptor which types \(ownerName) allowed it to read.")
    }

    private func buildRecords(_ args: ParsedArgs, limit: Int) async throws -> HealthReply {
        let type = try HealthType.parse(try args.getPositional(at: 0, label: "record type (see 'receptor health types')"))
        guard type.hasRecords else {
            throw UsageError("the record type \(type.key) has no single records on iPhone; use 'receptor health daily \(type.key)'")
        }
        let sinceMs = try args.findOpt("since").map { try time.parse($0, option: "since") } ?? time.nowMs - Self.defaultSinceMs
        guard sinceMs <= time.nowMs else {
            throw UsageError("--since is in the future")
        }
        try await HealthAccessCheck.requireAsked(source, ownerName: ownerName)
        let range = HealthRange(startMs: sinceMs, endMs: time.nowMs)
        let records = try await source.listRecords(type, range: range, limit: limit + 1)
        let rows = HealthRows(time: time)
        let limited = try await HealthNotes(source: source, time: time).findLimited(type, startMs: sinceMs)
        return HealthReply(
            rows: records.prefix(limit).map(rows.build),
            empty: HealthNotes.buildEmpty(type, when: "since \(time.format(sinceMs))"),
            note: limited,
            hasMore: records.count > limit
        )
    }
}
