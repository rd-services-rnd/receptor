import ContactsUI
import EventKit
import EventKitUI
import ReceptorCore
import SwiftUI

enum ActivityItemPageRoute: Identifiable {
    case contact(id: String)
    case event(EventTarget)

    var id: String {
        switch self {
        case .contact(let id), .event(.single(let id)), .event(.occurrence(let id, _)), .event(.series(let id)): id
        }
    }
}

struct ActivityItemPage: View {
    @Environment(\.dismiss) private var dismiss
    let route: ActivityItemPageRoute

    var body: some View {
        NavigationStack {
            content
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Done") { dismiss() }
                    }
                }
                .toolbarTitleDisplayMode(.inline)
        }
        .screenId(ScreenIds.activityItemPage)
    }

    @ViewBuilder
    private var content: some View {
        switch route {
        case .contact(let id):
            if let contact = StoredContact.find(id: id) {
                ContactPage(contact: contact)
                    .ignoresSafeArea()
            } else {
                gone
            }
        case .event(let target):
            if let stored = StoredEvent.find(target) {
                EventPage(stored: stored)
                    .ignoresSafeArea()
            } else {
                gone
            }
        }
    }

    private var gone: some View {
        ContentUnavailableView(ActivityItemText.missing, systemImage: "questionmark.folder")
    }
}

@MainActor
private enum StoredContact {
    static func find(id: String) -> CNContact? {
        do {
            return try CNContactStore().unifiedContact(
                withIdentifier: id,
                keysToFetch: [CNContactViewController.descriptorForRequiredKeys()]
            )
        } catch {
            AppLog.record(.activityContactUnreadable)
            return nil
        }
    }
}

private struct StoredEvent {
    let event: EKEvent
    let source: SystemCalendarSource

    static func find(_ target: EventTarget) -> StoredEvent? {
        let source = SystemCalendarSource(store: EKEventStore())
        return source.findStored(target).map { StoredEvent(event: $0, source: source) }
    }
}

private struct ContactPage: UIViewControllerRepresentable {
    let contact: CNContact

    func makeUIViewController(context: Context) -> CNContactViewController {
        let controller = CNContactViewController(for: contact)
        controller.allowsEditing = false
        controller.contactStore = CNContactStore()
        SpinnerBehind.add(to: controller)
        return controller
    }

    func updateUIViewController(_ controller: CNContactViewController, context: Context) {}
}

private struct EventPage: UIViewControllerRepresentable {
    let stored: StoredEvent

    func makeCoordinator() -> SystemCalendarSource {
        stored.source
    }

    func makeUIViewController(context: Context) -> EKEventViewController {
        let controller = EKEventViewController()
        controller.event = stored.event
        controller.allowsEditing = false
        return controller
    }

    func updateUIViewController(_ controller: EKEventViewController, context: Context) {}
}
