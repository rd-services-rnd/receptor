import ReceptorCore
import Testing

struct PhotoBackgroundPolicyTests {
    @Test func schedulingStopsOnlyWhenAllSwitchesAreOff() {
        for (outcome, seconds) in [
            (PhotoBackgroundRunOutcome.workRemaining, 900), (.complete, 21_600), (.waitingOnCloudOrPreview, 21_600)
        ] {
            for enabled in [false, true] {
                #expect(PhotoBackgroundSchedule.findDelaySeconds(
                    isAnySwitchOn: enabled, outcome: outcome, hasPendingDeletion: true
                ) == 900)
            }
            #expect(PhotoBackgroundSchedule.findDelaySeconds(isAnySwitchOn: false, outcome: outcome) == nil)
            #expect(PhotoBackgroundSchedule.findDelaySeconds(isAnySwitchOn: true, outcome: outcome) == seconds)
        }
    }

    @Test func backgroundComputePrefersTheNeuralEngineAndNeverChoosesTheGpu() {
        let devices: [PhotoComputeDeviceKind] = [.gpu, .cpu, .neuralEngine]
        #expect(PhotoComputeChoice.findBackgroundDevice(in: devices) == .neuralEngine)
        #expect(PhotoComputeChoice.findBackgroundDevice(in: devices, allowNeuralEngine: false) == .cpu)
        #expect(PhotoComputeChoice.findBackgroundDevice(in: [.gpu, .cpu]) == .cpu)
        #expect(PhotoComputeChoice.findBackgroundDevice(in: [.neuralEngine], allowNeuralEngine: false) == nil)
        #expect(PhotoComputeChoice.findBackgroundDevice(in: [.gpu]) == nil)
        #expect(PhotoComputeChoice.findBackgroundDevice(in: []) == nil)
    }
}
