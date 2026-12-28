import Foundation

public enum EventTarget: Sendable, Equatable {
    case single(id: String)
    case occurrence(id: String, startMs: Int64)
    case series(id: String)

    static let occurrenceOption = "occurrence"
    static let seriesOption = "series"
    static let everyEvent = "Every event in the series"
    static let everyUnchangedEvent = "Every event except dates you’ve changed"
    private static let noun = "event"

    static func parse(_ call: IosCommandCall, phoneZone: TimeZone) throws -> EventTarget {
        let id = call.positionals[0]
        let isSeries = call.args.hasFlag(seriesOption)
        guard let occurrence = call.args.findOpt(occurrenceOption) else {
            return isSeries ? .series(id: id) : .single(id: id)
        }
        guard !isSeries else {
            throw UsageError("use --\(occurrenceOption) or --\(seriesOption), not both")
        }
        guard case .moment(let startMs) = try WrittenTime.parse(occurrence, option: occurrenceOption, zone: phoneZone) else {
            throw UsageError("--\(occurrenceOption) needs the occurrence time that receptor calendar events shows")
        }
        return .occurrence(id: id, startMs: startMs)
    }

    func requireEvent(in store: any EventStoring) throws -> CalendarEvent {
        guard let event = store.findEvent(self) else {
            if case .occurrence(let id, _) = self, let other = store.findEvent(.single(id: id)) {
                try Self.requireRepeating(other, option: Self.occurrenceOption)
                throw Reasons.fail(.notFound, "That series has no event at that time.", hint: Self.occurrenceHint)
            }
            throw buildMissing()
        }
        switch self {
        case .single:
            guard !event.isRepeating else {
                throw Reasons.fail(
                    .ambiguous,
                    "That event repeats.",
                    hint: "Use --\(Self.occurrenceOption) TIME for one event or --\(Self.seriesOption) for all of them."
                )
            }
        case .occurrence:
            try Self.requireRepeating(event, option: Self.occurrenceOption)
        case .series:
            try Self.requireRepeating(event, option: Self.seriesOption)
            guard !event.isDetached else {
                throw Reasons.fail(
                    .ambiguous,
                    "That event was changed apart from its series.",
                    hint: "Use the id of another event in the series, or --\(Self.occurrenceOption) TIME for this one."
                )
            }
        }
        return event
    }

    var id: String {
        switch self {
        case .single(let id), .occurrence(let id, _), .series(let id): id
        }
    }

    public static func isSameOccurrence(_ firstMs: Int64, _ secondMs: Int64) -> Bool {
        firstMs / msPerSecond == secondMs / msPerSecond
    }

    private static let msPerSecond: Int64 = 1000
    private static let occurrenceHint = "Use the occurrence time that receptor calendar events shows."
    private static let idHint = "Find ids with receptor calendar events."
    private static let lostFirstDateHint =
        "If the first date of a series was deleted, change its other dates one at a time with --\(occurrenceOption) TIME."

    private func buildMissing() -> CommandFailure {
        switch self {
        case .single(let id):
            ChangeCheck.buildMissing(Self.noun, id: id, hint: "\(Self.idHint) \(Self.lostFirstDateHint)")
        case .occurrence(let id, _):
            ChangeCheck.buildMissing(Self.noun, id: id, hint: Self.idHint)
        case .series(let id):
            Reasons.fail(
                .notFound,
                "No series with id \(id) can be changed as a whole. Nothing was done.",
                hint: "\(Self.lostFirstDateHint) \(Self.idHint)"
            )
        }
    }

    private static func requireRepeating(_ event: CalendarEvent, option: String) throws {
        guard event.isRepeating else {
            throw Reasons.fail(.failed, "That event doesn't repeat. Nothing was done.", hint: "Leave out --\(option).")
        }
    }
}
