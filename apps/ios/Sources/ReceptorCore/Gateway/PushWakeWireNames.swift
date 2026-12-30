import Foundation
import ReceptorProtocol

public enum PushWakeOpenWireNames {
    public enum ProvisionalEndpoint {
        public static let registerPushTokenMethod = "PUT"
        public static let unregisterPushTokenMethod = "DELETE"
        public static let pushTokenPath = "/v1/phone/push-token"
        public static let activityTokenPath = "/v1/phone/activity-token"
    }

    public enum ProvisionalPushTokenBodyField {
        public static let platform = "platform"
        public static let apnsToken = "apnsToken"
        public static let activityToken = "activityToken"
        public static let apnsEnv = "apnsEnv"
        public static let bundleId = "bundleId"
    }

    public enum ProvisionalPushPlatform {
        public static let ios = "ios"
    }

    public enum ProvisionalApnsEnvironment: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
        case production = "production"
        case sandbox = "sandbox"
    }

    public enum ProvisionalApnsPayloadField {
        public static let aps = "aps"
        public static let contentAvailable = "content-available"
        public static let wake = "wake"
        public static let wakeKind = "wakeKind"
        public static let sentAtMs = "sentAtMs"
    }

    public enum ProvisionalWakeKind: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
        case background = "background"
        case alert = "alert"
        case activity = "liveactivity"
    }

    public enum ActivityStart {
        public static let attributesType = "WakeAttributes"
        public static let wakeId = "wakeId"
        public static let sentAtMs = "sentAtMs"
        public static let deadlineMs = "deadlineMs"
        public static let phase = "phase"
    }

    public enum ProvisionalSocketHeader {
        public static let platform = "receptor-platform"
    }

    public enum ProvisionalCloseCode {
        public static let normalIdleClose = 1000
        public static let relayDeletedClose = RelayControlConstants.deletedCloseCode
    }

    public enum ProvisionalCloseReason {
        public static let idle = "idle"
        public static let backgroundBudget = "background-budget"
        public static let ownerPaused = "paused"
        public static let backgrounded = "backgrounded"
    }
}
