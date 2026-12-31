import Foundation
import ReceptorCore
import SwiftUI

struct AddPhoneRow: View {
    let symbolName: String
    let row: AddPhoneText.Row
    let action: () -> Void

    var body: some View {
        ChevronButton(action: action) {
            IconBeside(symbolName: symbolName) {
                VStack(alignment: .leading, spacing: Dimens.unit) {
                    Text(row.title)
                        .font(ReceptorType.sectionTitle)
                        .foregroundStyle(ReceptorPalette.text)
                    if let detail = row.detail {
                        Text(detail)
                            .font(ReceptorType.second)
                            .foregroundStyle(ReceptorPalette.text2)
                    }
                }
            }
        }
        .padding(.vertical, Dimens.labelGap)
        .frame(minHeight: Dimens.phoneRow)
        .listRowInsets(EdgeInsets(top: 0, leading: Dimens.inset, bottom: 0, trailing: Dimens.inset))
    }
}

struct AddPhoneHeading: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let title: String
    let drawnPhones: Int

    var body: some View {
        ScreenHeading(title: title)
        if !textSize.isAccessibilitySize {
            PhonesDrawing(count: drawnPhones)
                .clipShape(RoundedRectangle(cornerRadius: Dimens.groupRadius))
        }
    }
}

struct AddPhoneOutcome: View {
    @Environment(AddPhoneModel.self) private var addPhone
    let attempt: SetupAttempt

    var body: some View {
        if Self.isShown(attempt, isAdding: addPhone.isAdding) {
            SetupRequestSection(attempt: attempt, place: .phoneChoice)
        }
    }

    static func isShown(_ attempt: SetupAttempt, isAdding: Bool) -> Bool {
        !isAdding && (attempt.currentRequest?.ending != nil || attempt.isWaitingToFinish)
    }
}

struct AddPhoneNotice: View {
    @Environment(AddPhoneModel.self) private var addPhone
    let app: ConnectApp

    var body: some View {
        if let notice = addPhone.notice {
            Section {
                ProofErrorRow(message: notice)
                    .font(ReceptorType.body)
                    .accessibilityIdentifier(ScreenIds.addPhoneNotice)
                if let link = addPhone.buildAgentsLink(for: app) {
                    AiAppLinkButton(link: link, identifier: ScreenIds.addPhoneOpenAgents)
                }
            }
        }
    }
}

struct AddPhoneProgress: View {
    @Environment(AddPhoneModel.self) private var addPhone
    let app: ConnectApp

    var body: some View {
        if addPhone.isAdding {
            Section {
                MarkBeside {
                    ProgressView()
                } content: {
                    Text("Connecting \(app.label) to this \(DeviceWord.model)…")
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text)
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier(ScreenIds.addPhoneProgress)
            }
        }
    }
}

enum LastSeenText {
    static func build(_ phone: AgentPhone) -> String {
        build(phone.lastSeenAtMs, nowMs: TimeText.nowMs())
    }

    static func build(_ seenAtMs: Int64?, nowMs: Int64, calendar: Calendar = .current, locale: Locale = .current) -> String {
        guard let seenAtMs else {
            return "Last seen unavailable"
        }
        let seen = TimeText.toDate(seenAtMs)
        let now = TimeText.toDate(nowMs)
        if PastDay.find(seen, now: now, calendar: calendar, locale: locale) == .today {
            return "Last seen today at \(TimeText.buildClock(seenAtMs))"
        }
        guard calendar.isDate(seen, equalTo: now, toGranularity: .year) else {
            let style = Date.FormatStyle(locale: locale, calendar: calendar, timeZone: calendar.timeZone)
            return "Last seen on \(seen.formatted(style.day().month(.wide).year()))"
        }
        return "Last seen \(PastDay.buildClockWithDay(seenAtMs, nowMs: nowMs, calendar: calendar, locale: locale))"
    }
}
