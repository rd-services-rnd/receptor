import ReceptorCore
import SwiftUI

struct LiveCameraPreview: View {
    let preview: CameraPreview

    var body: some View {
        if let shot = preview.shot {
            CameraPreviewScreen(shot: shot, secondsLeft: preview.secondsLeft, cancel: preview.cancel) {
                if preview.secondsLeft != nil {
                    Viewfinder(session: preview.camera.feed.session)
                }
            }
        }
    }
}

struct CameraPreviewScreen<Picture: View>: View {
    let shot: CameraShot
    let secondsLeft: Int?
    let cancel: () -> Void
    @ViewBuilder let picture: () -> Picture

    var body: some View {
        VStack(spacing: 0) {
            VStack(spacing: Dimens.labelGap) {
                Text(verbatim: CameraText.buildInUse(agentName: shot.agentName, lens: shot.lens))
                    .font(ReceptorType.title)
                    .foregroundStyle(ReceptorPalette.text)
                    .accessibilityAddTraits(.isHeader)
                Text(verbatim: CameraText.buildCountdown(secondsLeft: secondsLeft ?? CameraShot.countdownSeconds))
                    .font(ReceptorType.body)
                    .monospacedDigit()
                    .foregroundStyle(ReceptorPalette.text2)
                    .accessibilityAddTraits(.updatesFrequently)
            }
            .multilineTextAlignment(.center)
            .padding(Dimens.inset)
            .frame(maxWidth: .infinity)
            Color.black
                .overlay { picture() }
                .clipped()
                .accessibilityHidden(true)
            BottomActions(background: ReceptorPalette.surface) {
                Button("Cancel", action: cancel)
                    .buttonStyle(CapsuleButtonStyle(kind: .outline))
                    .accessibilityIdentifier(ScreenIds.cameraCancel)
            }
        }
        .background(ReceptorPalette.surface)
        .screenId(ScreenIds.camera)
    }
}
