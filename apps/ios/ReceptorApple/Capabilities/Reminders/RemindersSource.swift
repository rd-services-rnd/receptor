import Foundation
import ReceptorCore

protocol RemindersSource: IosAccessSource, ReminderStoring {
    func listReminders(listId: String?, includeDone: Bool) async -> [ReminderItem]
}
