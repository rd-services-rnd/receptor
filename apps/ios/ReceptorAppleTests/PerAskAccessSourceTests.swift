import ReceptorCore
import Synchronization
import Testing
@testable import Receptor

struct PerAskAccessSourceTests {
    @Test func aSourceIsBuiltOnlyWhenIosIsAsked() async {
        let fake = FakeAccess(.notAsked, afterAsk: .granted)
        let builds = Atomic(0)
        let source = PerAskAccessSource(readAccess: { fake.find() }, build: {
            builds.add(1, ordering: .relaxed)
            return FakeAccessSource(fake: fake)
        })

        #expect(source.findAccess() == .notAsked)
        #expect(builds.load(ordering: .relaxed) == 0)
        #expect(await source.askAccess() == .granted)
        #expect(builds.load(ordering: .relaxed) == 1)
        #expect(source.findAccess() == .granted)
        #expect(builds.load(ordering: .relaxed) == 1)
    }
}
