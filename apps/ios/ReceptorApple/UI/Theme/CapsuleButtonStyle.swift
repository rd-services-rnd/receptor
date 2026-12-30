import SwiftUI

enum CapsuleKind {
    case ink
    case tonal
    case outline
    case destructive
}

struct CapsuleButtonStyle: ButtonStyle {
    let kind: CapsuleKind
    var isFullWidth = true

    @Environment(\.isEnabled) private var isEnabled

    static let pressedScale: CGFloat = 0.97
    static let pressedOpacity: Double = 0.5
    static let shape = RoundedRectangle(cornerRadius: Dimens.button / 2)

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(ReceptorType.rowTitle)
            .foregroundStyle(foreground)
            .multilineTextAlignment(.center)
            .padding(.horizontal, Dimens.section)
            .padding(.vertical, Dimens.labelGap)
            .frame(maxWidth: isFullWidth ? .infinity : nil, minHeight: Dimens.button)
            .background(Self.shape.fill(fill))
            .overlay(Self.shape.strokeBorder(edge, lineWidth: Dimens.hairline))
            .contentShape(Self.shape)
            .scaleEffect(configuration.isPressed ? Self.pressedScale : 1)
    }

    private var foreground: Color {
        guard isEnabled else {
            return ReceptorPalette.text2
        }
        return switch kind {
        case .ink: ReceptorPalette.onInk
        case .tonal, .outline: ReceptorPalette.text
        case .destructive: ReceptorPalette.danger
        }
    }

    private var fill: Color {
        guard isEnabled else {
            return ReceptorPalette.tonal
        }
        return switch kind {
        case .ink: ReceptorPalette.ink
        case .tonal: ReceptorPalette.tonal
        case .outline, .destructive: .clear
        }
    }

    private var edge: Color {
        guard isEnabled else {
            return .clear
        }
        return switch kind {
        case .ink, .tonal: .clear
        case .outline: ReceptorPalette.edge
        case .destructive: ReceptorPalette.danger
        }
    }
}

struct PillButtonStyle: ButtonStyle {
    static let horizontalPadding: CGFloat = 16
    static let verticalPadding: CGFloat = 8
    static let shape = RoundedRectangle(cornerRadius: Dimens.pill / 2)

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(ReceptorType.sectionLabel)
            .foregroundStyle(ReceptorPalette.text)
            .padding(.horizontal, Self.horizontalPadding)
            .padding(.vertical, Self.verticalPadding)
            .frame(minHeight: Dimens.pill)
            .background(Self.shape.fill(ReceptorPalette.tonal))
            .contentShape(TouchArea(leastHeight: Dimens.pillTouch))
            .scaleEffect(configuration.isPressed ? CapsuleButtonStyle.pressedScale : 1)
    }
}

struct QuietButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(ReceptorType.rowTitle)
            .foregroundStyle(ReceptorPalette.text2)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity, minHeight: Dimens.touch)
            .contentShape(Rectangle())
            .opacity(configuration.isPressed ? CapsuleButtonStyle.pressedOpacity : 1)
    }
}

struct RoundButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(ReceptorType.rowTitle)
            .foregroundStyle(ReceptorPalette.text)
            .frame(width: Dimens.touch, height: Dimens.touch)
            .background(Circle().fill(ReceptorPalette.surface))
            .overlay(Circle().strokeBorder(ReceptorPalette.edge, lineWidth: Dimens.hairline))
            .contentShape(Circle())
            .scaleEffect(configuration.isPressed ? CapsuleButtonStyle.pressedScale : 1)
    }
}
