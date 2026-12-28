import CoreGraphics
import CoreML
import Foundation
import ImageIO
import ReceptorCore
import Synchronization
import UIKit
import Vision

enum PhotoSkipReason: Sendable, Equatable {
    case inCloud, previewUnavailable, temporaryFailure
}

enum PhotoAnalysisOutcome: Sendable, Equatable {
    case analyzed(
        labels: [PhotoLabel]?, recognizedText: String?, labelsSkipped: PhotoSkipReason?, textSkipped: PhotoSkipReason?,
        labelsUnreadable: Bool = false, textUnreadable: Bool = false
    )
    case skipped(PhotoSkipReason)
    case unreadable

    private var skips: [PhotoSkipReason] {
        switch self {
        case .analyzed(_, _, let labels, let text, _, _): [labels, text].compactMap { $0 }
        case .skipped(let reason): [reason]
        case .unreadable: []
        }
    }

    var isInCloud: Bool { skips.contains(.inCloud) }

    var isWaitingOnCloudOrPreview: Bool {
        let reasons = skips
        return !reasons.isEmpty && !reasons.contains(.temporaryFailure)
    }
}

protocol PhotoAssetAnalyzing: PhotoSubjectCatalog, Sendable {
    var labellerRevision: String { get }
    var textRevision: String { get }
    func analyze(
        photoId: String, needLabels: Bool, needText: Bool, allowCloudDownloadForText: Bool, isBackground: Bool
    ) async -> PhotoAnalysisOutcome
}

final class VisionPhotoAnalyzer: PhotoAssetAnalyzing, @unchecked Sendable {
    static let labelMaxPx = 512
    static let textMaxPx = 1600
    static let storageMinConfidence: Float = 0.25
    let labellerRevision = "classify-\(ClassifyImageRequest().revision)"
    let textRevision = "text-\(RecognizeTextRequest().revision)"
    private let library: any PhotoSearchLibraryAccessing
    private let subjects = Mutex<[String]?>(nil)
    private let active = Mutex(false)

    private let isAppInBackground: @Sendable () async -> Bool

    init(
        library: any PhotoSearchLibraryAccessing,
        isAppInBackground: @escaping @Sendable () async -> Bool = {
            await MainActor.run { UIApplication.shared.applicationState != .active }
        }
    ) {
        self.isAppInBackground = isAppInBackground
        self.library = library
    }

    func listKnownSubjects() -> [String] {
        subjects.withLock {
            if let known = $0 { return known }
            let known = PhotoSubjects.listSortedDistinct(ClassifyImageRequest().supportedIdentifiers)
            $0 = known
            return known
        }
    }

    func analyze(
        photoId: String, needLabels: Bool, needText: Bool, allowCloudDownloadForText: Bool, isBackground: Bool
    ) async -> PhotoAnalysisOutcome {
        guard !Task.isCancelled, active.withLock({ busy in
            guard !busy else { return false }
            busy = true
            return true
        }) else { return .skipped(.temporaryFailure) }
        defer { active.withLock { $0 = false } }
        var labels: [PhotoLabel]?
        var text: String?
        var labelsSkipped: PhotoSkipReason?
        var textSkipped: PhotoSkipReason?
        var labelsUnreadable = false
        var textUnreadable = false
        do {
            if needLabels {
                switch await library.loadLocalPreview(id: photoId, maxPx: Self.labelMaxPx) {
                case .image(let image, let orientation):
                    try Task.checkCancellation()
                    let observations = try await performRequest(
                        { ClassifyImageRequest() }, on: image, orientation: orientation, isBackground: isBackground
                    )
                    labels = observations.filter { $0.confidence >= Self.storageMinConfidence }
                        .map { PhotoLabel(text: $0.identifier, confidence: $0.confidence) }
                case .inCloud: labelsSkipped = .inCloud
                case .previewUnavailable: labelsSkipped = .previewUnavailable
                case .temporaryFailure: labelsSkipped = .temporaryFailure
                case .unreadable: labelsUnreadable = true
                case .cancelled: return .skipped(.temporaryFailure)
                }
            }
            try Task.checkCancellation()
            if needText {
                switch await library.loadFullImage(id: photoId, maxPx: Self.textMaxPx, allowNetwork: allowCloudDownloadForText) {
                case .image(let image, let orientation):
                    try Task.checkCancellation()
                    let observations = try await performRequest(
                        Self.makeTextRequest, on: image, orientation: orientation, isBackground: isBackground
                    )
                    text = observations.compactMap { $0.topCandidates(1).first?.string }.joined(separator: "\n")
                case .inCloud: textSkipped = .inCloud
                case .previewUnavailable: textSkipped = .previewUnavailable
                case .temporaryFailure: textSkipped = .temporaryFailure
                case .unreadable: textUnreadable = true
                case .cancelled: return .skipped(.temporaryFailure)
                }
            }
            try Task.checkCancellation()
        } catch {
            PhotoSearchLog.record(.analysisFailed, code: (error as NSError).code)
            return .skipped(.temporaryFailure)
        }
        if labels == nil, text == nil, !labelsUnreadable, !textUnreadable {
            if let labelsSkipped, let textSkipped, labelsSkipped != textSkipped {
                return .analyzed(labels: nil, recognizedText: nil, labelsSkipped: labelsSkipped, textSkipped: textSkipped)
            }
            return .skipped(labelsSkipped ?? textSkipped ?? .temporaryFailure)
        }
        return .analyzed(
            labels: labels, recognizedText: text, labelsSkipped: labelsSkipped, textSkipped: textSkipped,
            labelsUnreadable: labelsUnreadable, textUnreadable: textUnreadable
        )
    }

    private static func makeTextRequest() -> RecognizeTextRequest {
        var request = RecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = true
        request.automaticallyDetectsLanguage = true
        return request
    }

    private enum BackgroundComputeError: Error {
        case noNonGpuDevice
    }

    private func performRequest<R: ImageProcessingRequest>(
        _ makeRequest: () -> R, on image: CGImage, orientation: CGImagePropertyOrientation, isBackground: Bool
    ) async throws -> R.Result {
        let runInBackground = isBackground ? true : await isAppInBackground()
        try Task.checkCancellation()
        var request = makeRequest()
        guard runInBackground else { return try await request.perform(on: image, orientation: orientation) }
        let canFallbackToCpu = try Self.configureBackgroundCompute(&request, allowNeuralEngine: true)
        do {
            return try await request.perform(on: image, orientation: orientation)
        } catch {
            guard canFallbackToCpu, !Task.isCancelled else { throw error }
            PhotoSearchLog.record(.analysisFailed, code: (error as NSError).code)
            var cpuRequest = makeRequest()
            _ = try Self.configureBackgroundCompute(&cpuRequest, allowNeuralEngine: false)
            try Task.checkCancellation()
            return try await cpuRequest.perform(on: image, orientation: orientation)
        }
    }

    private static func configureBackgroundCompute<R: VisionRequest>(_ request: inout R, allowNeuralEngine: Bool) throws -> Bool {
        let stages = request.supportedComputeStageDevices
        guard !stages.isEmpty else { throw BackgroundComputeError.noNonGpuDevice }
        var usesNeuralEngine = false
        var allSupportCpu = true
        for (stage, devices) in stages {
            let kinds = devices.compactMap(deviceKind)
            guard let choice = PhotoComputeChoice.findBackgroundDevice(in: kinds, allowNeuralEngine: allowNeuralEngine),
                  let device = devices.first(where: { deviceKind($0) == choice }) else {
                throw BackgroundComputeError.noNonGpuDevice
            }
            request.setComputeDevice(device, for: stage)
            if choice == .neuralEngine { usesNeuralEngine = true }
            if !kinds.contains(.cpu) { allSupportCpu = false }
        }
        return usesNeuralEngine && allSupportCpu
    }

    private static func deviceKind(_ device: MLComputeDevice) -> PhotoComputeDeviceKind? {
        switch device {
        case .neuralEngine: .neuralEngine
        case .cpu: .cpu
        case .gpu: .gpu
        @unknown default: nil
        }
    }
}
