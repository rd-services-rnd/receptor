import SwiftUI

enum ReceptorType {
    static let state = Font.largeTitle.weight(.medium)
    static let question = Font.title2
    static let title = Font.title2.weight(.semibold)
    static let screenTitle = Font.largeTitle.weight(.bold)
    static let brand = Font.title2.weight(.semibold)
    static let sectionTitle = Font.headline
    static let bannerTitle = Font.title3.weight(.semibold)
    static let body = Font.body
    static let rowTitle = Font.body.weight(.medium)
    static let second = Font.subheadline
    static let sectionLabel = Font.subheadline.weight(.medium)
    static let band = Font.subheadline.weight(.semibold)
    static let mono = Font.footnote.monospaced()
    static let countdown = Font.subheadline.monospacedDigit()
    static let bandTracking: CGFloat = 0.6
    static let matchNumber = Font.title.weight(.medium).monospacedDigit()
}
