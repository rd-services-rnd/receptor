import ReceptorCore
import SwiftUI

struct LiveCameraPreview: View {
    let preview: CameraPreview

    var body: some View {
        if let shot = preview.shot {
            CameraPreviewScreen(shot: shot, secondsLeft: preview.secondsLeft, count: preview.session.count, cancel: preview.cancel) {
                Viewfinder(session: preview.camera.feed.session, owner: preview)
                    .onDisappear { preview.cancel() }
            }
        }
    }
}

struct CameraPreviewScreen<Picture: View>: View {
    let shot: CameraShot
    let secondsLeft: Int?
    var count = 0
    let cancel: () -> Void
    @ViewBuilder let picture: () -> Picture

    var body: some View {
        VStack(spacing: 0) {
            VStack(spacing: Dimens.labelGap) {
                Text(verbatim: CameraText.buildInUse(agentName: shot.agentName))
                    .font(ReceptorType.title)
                    .lineLimit(3)
                    .foregroundStyle(ReceptorPalette.text)
                    .accessibilityAddTraits(.isHeader)
                Text(verbatim: secondsLeft.map(CameraText.buildCountdown) ?? CameraText.buildCount(count))
                    .font(ReceptorType.body)
                    .monospacedDigit()
                    .foregroundStyle(ReceptorPalette.text2)
                    .accessibilityAddTraits(.updatesFrequently)
            }
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .padding(Dimens.inset)
            .frame(maxWidth: .infinity)
            Color.black
                .overlay { picture() }
                .clipped()
                .accessibilityHidden(true)
            BottomActions(background: ReceptorPalette.surface) {
                Button("Done", action: cancel)
                    .buttonStyle(CapsuleButtonStyle(kind: .outline))
                    .accessibilityIdentifier(ScreenIds.cameraCancel)
            }
        }
        .background(ReceptorPalette.surface)
        .screenId(ScreenIds.camera)
    }
}
