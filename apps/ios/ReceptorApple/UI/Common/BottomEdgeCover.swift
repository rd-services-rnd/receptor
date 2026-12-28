import SwiftUI

struct BottomEdgeCover: View {
    let background: Color

    var body: some View {
        Color.clear
            .frame(height: 0)
            .background(background, ignoresSafeAreaEdges: .bottom)
    }
}
