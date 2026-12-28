public enum SendEstimate {
    public static let oneWakeBytes: Int64 = 10_000_000
    public static let keepOpenNote = "Too big to send while the phone is asleep. The owner needs Receptor open until it's sent."

    public static func isTooBigForOneWake(sizeBytes: Int64) -> Bool {
        sizeBytes > oneWakeBytes
    }
}
