import UIKit

enum DeviceWord {
    @MainActor
    static var noun: String {
        isPad ? "iPad" : "phone"
    }

    @MainActor
    static var isPad: Bool {
        UIDevice.current.userInterfaceIdiom == .pad
    }
}
