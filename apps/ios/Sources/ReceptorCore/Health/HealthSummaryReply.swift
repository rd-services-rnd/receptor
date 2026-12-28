import Foundation

struct HealthSummaryRequest: Sendable, Equatable {
    let types: [HealthType]
    let period: HealthPeriod

    static func parse(_ args: ParsedArgs) throws -> HealthSummaryRequest {
        guard !args.positionals.isEmpty else {
            return HealthSummaryRequest(types: HealthSummaries.types, period: try HealthPeriod.parse(args.findOpt("days")))
        }
        return try parseOne(args)
    }

    static func parseOne(_ args: ParsedArgs) throws -> HealthSummaryRequest {
        let name = try args.getPositional(at: 0, label: "type (\(HealthType.dailyKeys))")
        return HealthSummaryRequest(types: [try HealthType.parseDaily(name).type], period: try HealthPeriod.parse(args.findOpt("days")))
    }
}

struct HealthSummaryReply: Sendable {
    static let todayNote = "Today is left out because it isn't finished."

    let source: any HealthReading
    let time: HealthTimes

    func build(_ request: HealthSummaryRequest) async throws -> HealthReply {
        let found = try await listSummaries(request)
        let missing = request.types.filter { type in !found.contains { $0.type == type } }
        let empty = buildEmpty(missing, period: request.period)
        return HealthReply(
            rows: found.map(Self.buildRow),
            empty: empty,
            note: found.isEmpty || missing.isEmpty ? Self.todayNote : "\(Self.todayNote) \(empty)"
        )
    }

    func getSummary(_ request: HealthSummaryRequest) async throws -> HealthSummary {
        guard let summary = try await listSummaries(request).first else {
            throw Reasons.fail(.notFound, buildEmpty(request.types, period: request.period))
        }
        return summary
    }

    private func listSummaries(_ request: HealthSummaryRequest) async throws -> [HealthSummary] {
        let earliest = try await source.listEarliestShared()
        let summaries = HealthSummaries(source: source, time: time)
        var found: [HealthSummary] = []
        for type in request.types {
            if let summary = try await summaries.find(type, period: request.period, sharedFromMs: earliest[type]) {
                found.append(summary)
            }
        }
        return found
    }

    private func buildEmpty(_ types: [HealthType], period: HealthPeriod) -> String {
        let span = HealthPeriodDays.build(period, today: time.today)
        return HealthNotes.buildEmpty(types, when: "between \(span.first.text) and \(span.last.text)")
    }

    private static func buildRow(_ summary: HealthSummary) -> HealthRow {
        let measure = summary.type.daily
        return HealthRow([
            "type": .string(summary.type.key),
            "unit": measure.map { .string($0.unit) },
            "from": summary.days.first.map { .string($0.day.text) },
            "to": summary.days.last.map { .string($0.day.text) },
            "days": .int(Int64(summary.period.days)),
            "days_recorded": .int(Int64(summary.daysRecorded)),
            "average": HealthText.rounded(summary.average),
            "average_of": measure.map { .string($0.averageBasis.text) },
            "previous_average": HealthText.rounded(summary.previousAverage),
            "previous_days_recorded": summary.previousDaysRecorded.map { .int(Int64($0)) } ?? .null,
            "change": HealthText.rounded(summary.change),
            "change_unknown": findChangeUnknown(summary).map(JsonValue.string),
            "highest": HealthText.rounded(summary.highest?.value),
            "highest_date": summary.highest.map { .string($0.day.text) },
            "lowest": HealthText.rounded(summary.lowest?.value),
            "lowest_date": summary.lowest.map { .string($0.day.text) },
            "measure": summary.type.dailyMeasure.map(JsonValue.string),
        ])
    }

    private static func findChangeUnknown(_ summary: HealthSummary) -> String? {
        switch summary.earlier {
        case .average: nil
        case .noData: "Nothing was shared or recorded in the \(summary.period.days) days before. iOS doesn't say which."
        case .notShared(let from):
            "iOS shares \(summary.type.key) only from \(from), so the \(summary.period.days) days before can't be compared."
        }
    }
}
