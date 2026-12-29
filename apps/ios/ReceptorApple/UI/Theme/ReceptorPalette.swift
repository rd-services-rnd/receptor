import SwiftUI
import UIKit

enum ReceptorPalette {
    static let bg = pair(light: 0xF0F0F0, dark: 0x1B1B1B, system: .systemGroupedBackground)
    static let surface = pair(light: 0xFFFFFF, dark: 0x303030, system: .secondarySystemGroupedBackground)
    static let divider = pair(light: 0xE2E2E2, dark: 0x464646, system: .separator)
    static let edge = pair(light: 0x757575, dark: 0x909090)
    static let tonal = pair(light: 0xE2E2E2, dark: 0x464646)
    static let text = pair(light: 0x1B1B1B, dark: 0xF0F0F0, system: .label)
    static let text2 = pair(light: 0x5E5E5E, dark: 0xABABAB)
    static let chevron = Color(uiColor: .tertiaryLabel)
    static let ink = pair(light: 0x1B1B1B, dark: 0xF0F0F0)
    static let onInk = pair(light: 0xFFFFFF, dark: 0x1B1B1B)
    static let ok = pair(light: 0x1B7F4B, dark: 0x7BD9A4)
    static let okBg = pair(light: 0xEDF8F1, dark: 0x173D28)
    static let ask = pair(light: 0x9A5B00, dark: 0xFFC06B)
    static let askBg = pair(light: 0xFFEFD6, dark: 0x4A3200)
    static let danger = pair(light: 0xB3261E, dark: 0xFFB4AB)
    static let dangerBg = pair(light: 0xFCE4E1, dark: 0x5C1A14)

    private static func pair(light: UInt32, dark: UInt32, system: UIColor? = nil) -> Color {
        if let system {
            return Color(uiColor: system)
        }
        return Color(uiColor: UIColor { traits in
            toUIColor(rgb: traits.userInterfaceStyle == .dark ? dark : light)
        })
    }

    private static func toUIColor(rgb: UInt32) -> UIColor {
        UIColor(
            red: CGFloat((rgb >> 16) & 0xFF) / 255,
            green: CGFloat((rgb >> 8) & 0xFF) / 255,
            blue: CGFloat(rgb & 0xFF) / 255,
            alpha: 1
        )
    }
}
