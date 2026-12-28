import Foundation

public enum GatewayRefusal {
    public static let unavailableText = "Receptor can't take this request right now. Try again."

    public static func buildFrames(id: String) -> [GatewayFrame] {
        GatewayReply.buildFrames(
            id: id,
            status: 503,
            headers: ["content-type": "text/plain"],
            body: unavailableText
        ).map(GatewayFrame.text)
    }
}
