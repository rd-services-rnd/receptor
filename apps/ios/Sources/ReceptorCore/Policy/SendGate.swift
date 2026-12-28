import Foundation

public enum SendGate {
    public static func shouldAsk(asksForKind: Bool, asksAfterReading: Bool, isTainted: Bool) -> Bool {
        asksForKind || (asksAfterReading && isTainted)
    }
}
