import SwiftUI

enum ActionPlace {
    case pinned
    case pageEnd

    static func find(_ textSize: DynamicTypeSize) -> ActionPlace {
        textSize.isAccessibilitySize ? .pageEnd : .pinned
    }
}

struct PageActionsAtLargeText<Actions: View>: View {
    @Environment(\.dynamicTypeSize) private var textSize
    @ViewBuilder let actions: () -> Actions

    var body: some View {
        if ActionPlace.find(textSize) == .pageEnd {
            VStack(spacing: Dimens.labelGap) {
                actions()
            }
            .frame(maxWidth: .infinity)
        }
    }
}

struct ListActionsAtLargeText<Actions: View>: View {
    @Environment(\.dynamicTypeSize) private var textSize
    @ViewBuilder let actions: () -> Actions

    var body: some View {
        if ActionPlace.find(textSize) == .pageEnd {
            Section {
                PageActionsAtLargeText(actions: actions)
                    .bareRow()
            }
        }
    }
}

private struct ActionsAtStandardText<Actions: View>: ViewModifier {
    @Environment(\.dynamicTypeSize) private var textSize
    let background: Color
    let page: PageColumn
    let spacingPt: CGFloat?
    var isShown = true
    @ViewBuilder let actions: () -> Actions

    func body(content: Content) -> some View {
        content.safeAreaInset(edge: .bottom, spacing: spacingPt) {
            if isShown && ActionPlace.find(textSize) == .pinned {
                BottomActions(background: background, page: page, content: actions)
            }
        }
    }
}

private struct ListActionsAtStandardText<Actions: View>: ViewModifier {
    @Environment(\.dynamicTypeSize) private var textSize
    let isShown: Bool
    @ViewBuilder let actions: () -> Actions

    func body(content: Content) -> some View {
        content
            .moreBelow(isShown: isShown && ActionPlace.find(textSize) == .pageEnd)
            .modifier(ActionsAtStandardText(
                background: ReceptorPalette.bg, page: .list, spacingPt: nil, isShown: isShown, actions: actions
            ))
    }
}

extension View {
    func actionsAtStandardText(
        background: Color = ReceptorPalette.bg,
        page: PageColumn = .centred,
        isShown: Bool = true,
        @ViewBuilder actions: @escaping () -> some View
    ) -> some View {
        modifier(ActionsAtStandardText(background: background, page: page, spacingPt: 0, isShown: isShown, actions: actions))
    }

    func listActionsAtStandardText(isShown: Bool = true, @ViewBuilder actions: @escaping () -> some View) -> some View {
        modifier(ListActionsAtStandardText(isShown: isShown, actions: actions))
    }
}
