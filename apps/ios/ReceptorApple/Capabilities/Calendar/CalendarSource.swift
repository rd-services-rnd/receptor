import Foundation
import ReceptorCore

protocol CalendarSource: IosAccessSource, EventStoring {
    func listEvents(fromMs: Int64, toMs: Int64, calendarId: String?) -> [CalendarEvent]
}
