import ReceptorCore
import SwiftUI
import WidgetKit

struct StatusWidget: Widget {
    static let kind = "app.receptor.ios.status"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: StatusTimeline()) { entry in
            StatusWidgetView(glance: entry.glance, nowMs: entry.atMs)
                .containerBackground(ReceptorPalette.surface, for: .widget)
        }
        .configurationDisplayName("Receptor")
        .description("Whether Receptor is on or paused, and any request waiting.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

struct StatusEntry: TimelineEntry {
    let atMs: Int64
    let glance: StatusGlance

    var date: Date {
        TimeText.toDate(atMs)
    }
}

struct StatusTimeline: TimelineProvider {
    func placeholder(in context: Context) -> StatusEntry {
        StatusEntry(atMs: TimeText.nowMs(), glance: .unknown)
    }

    func getSnapshot(in context: Context, completion: @escaping (StatusEntry) -> Void) {
        let nowMs = TimeText.nowMs()
        completion(StatusEntry(atMs: nowMs, glance: StatusGlance.build(Self.findSnapshot(), atMs: nowMs)))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<StatusEntry>) -> Void) {
        let nowMs = TimeText.nowMs()
        let snapshot = Self.findSnapshot()
        let changeTimesMs = [nowMs] + (snapshot?.listChangeTimesMs(afterMs: nowMs, zone: .current) ?? [])
        let entries = changeTimesMs.map { atMs in
            StatusEntry(atMs: atMs, glance: StatusGlance.build(snapshot, atMs: atMs))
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
