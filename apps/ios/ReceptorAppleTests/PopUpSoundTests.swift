import AVFoundation
import Testing
@testable import Receptor

struct PopUpSoundTests {
    @Test func thePopUpSoundIsInTheAppAndSilent() throws {
        let url = try #require(Bundle.main.url(forResource: LiveCardScreen.popUpSoundFile, withExtension: nil))
        let file = try AVAudioFile(forReading: url)
        let length = AVAudioFrameCount(file.length)
        let buffer = try #require(AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: length))
        try file.read(into: buffer)
        let samples = try #require(buffer.floatChannelData)
        #expect(length > 0)
        #expect((0..<Int(length)).allSatisfy { samples[0][$0] == 0 })
    }
}
