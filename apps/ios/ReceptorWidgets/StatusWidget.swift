import ReceptorCore
import SwiftUI
import WidgetKit

struct StatusWidget: Widget {
    static let kind = "app.receptor.ios.status"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: StatusTimeline()) { entry in
            StatusWidgetView(glance: entry.glance)
                .containerBackground(ReceptorPalette.surface, for: .widget)
        }
        .configurationDisplayName("Receptor")
        .description("Whether Receptor is on or paused, and any request waiting.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

struct StatusEntry: TimelineEntry {
    let date: Date
    let glance: StatusGlance
}

struct StatusTimeline: TimelineProvider {
    func placeholder(in context: Context) -> StatusEntry {
        StatusEntry(date: .now, glance: .unknown)
    }

    func getSnapshot(in context: Context, completion: @escaping (StatusEntry) -> Void) {
        let nowMs = TimeText.nowMs()
        completion(StatusEntry(date: TimeText.toDate(nowMs), glance: StatusGlance.build(Self.findSnapshot(), atMs: nowMs)))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<StatusEntry>) -> Void) {
        let nowMs = TimeText.nowMs()
        let snapshot = Self.findSnapshot()
        let changeTimesMs = [nowMs] + (snapshot?.listChangeTimesMs(afterMs: nowMs) ?? [])
        let entries = changeTimesMs.map { atMs in
            StatusEntry(date: TimeText.toDate(atMs), glance: StatusGlance.build(snapshot, atMs: atMs))
        }
        completion(Timeline(entries: entries, policy: .never))
    }

    private static func findSnapshot() -> StatusSnapshot? {
        do {
            let folder = try StorageFolder.createDefault()
            let fileUrl = folder.fileUrl(.status)
            guard FileManager.default.fileExists(atPath: fileUrl.path(percentEncoded: false)) else {
                return nil
            }
            return try StatusSnapshot.parse(Data(contentsOf: fileUrl))
        } catch {
            AppLog.record(.statusReadFailed)
            return nil
        }
    }
}
