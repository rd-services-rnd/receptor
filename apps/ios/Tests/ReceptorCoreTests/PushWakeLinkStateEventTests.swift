import Foundation
import Testing
@testable import ReceptorCore

@Suite("Push wake events from HostedLink states")
struct PushWakeLinkStateEventTests {
    private static let allPhases: [PushWakePhase] = [.sleeping, .connecting, .serving, .closing, .paused, .retired]
    private static let lostSocket = PushWakeEvent.webSocketDisconnected(closeCode: nil, isUnauthorized: false)

    @Test("A live socket reads as connected in every phase")
    func asleepIsConnected() {
        for phase in Self.allPhases {
            #expect(PushWakeEvent.find(from: .asleep(host: "h.example.test", isLinked: true), phase: phase) == .webSocketConnected)
            #expect(PushWakeEvent.find(from: .asleep(host: "h.example.test", isLinked: false), phase: phase) == .webSocketConnected)
        }
    }

    @Test("Connecting is not an event")
    func connectingIsNothing() {
        for phase in Self.allPhases {
            #expect(PushWakeEvent.find(from: .connecting, phase: phase) == nil)
        }
    }

    @Test("A failed attempt or session reads as a lost socket in every phase")
    func failedIsDisconnected() {
        for phase in Self.allPhases {
            #expect(PushWakeEvent.find(from: .failed(message: "x"), phase: phase) == Self.lostSocket)
            #expect(PushWakeEvent.find(from: .failed(message: "x", isSignInRefused: true), phase: phase) == .signInRefused)
        }
    }

    @Test("A given-up address reads as the relay's deleted close")
    func givenUpIsDeletedClose() {
        for phase in Self.allPhases {
            #expect(PushWakeEvent.find(from: .givenUp, phase: phase) == .webSocketDisconnected(closeCode: 4002, isUnauthorized: false))
        }
    }

    @Test("Off finishes a close the machine asked for and is ignored otherwise")
    func offOnlyWhileClosing() {
        for phase in Self.allPhases {
            let expected: PushWakeEvent? = phase == .closing ? Self.lostSocket : nil
            #expect(PushWakeEvent.find(from: .off, phase: phase) == expected)
        }
    }

    @Test("The relay-deleted mapping retires the machine")
    func givenUpRetiresMachine() throws {
        var machine = PushWakeMachine(phase: .serving)
        let event = try #require(PushWakeEvent.find(from: .givenUp, phase: machine.phase))
        let actions = machine.handle(event, atMs: 0)
        #expect(machine.phase == .retired)
        #expect(actions.contains(.forgetEnrolment))
    }
}
