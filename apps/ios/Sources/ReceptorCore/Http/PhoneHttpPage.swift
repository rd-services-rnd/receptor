import Foundation

public enum PhoneHttpPage {
    public static let contentSecurityPolicy = "default-src 'none'; style-src 'unsafe-inline'"
    public static let noReferrer = "no-referrer"
    public static let approveTitle = "Approve on your phone"
    public static let failedTitle = "Can't connect"
    public static let unknownApp = "An app"
    public static let somethingWentWrong = "Something went wrong."
    public static let chooseNumber = "Choose this number on your phone."
    private static let refreshSeconds = 1
    private static let style =
        "body{font:14px/20px system-ui,sans-serif;margin:0;padding:24px 16px;display:flex;justify-content:center}"
        + "main{max-width:440px;width:100%}h1{font-size:20px;font-weight:500}"
        + ".match{text-align:center;font-size:34px;line-height:40px;letter-spacing:.14em}"
        + "@media(prefers-color-scheme:dark){body{background:#111;color:#eee}}"

    public static func build(
        status: Int,
        title: String,
        bodyHtml: String,
        refreshTo: String? = nil
    ) -> PhoneHttpResponse {
        let refresh = refreshTo.map {
            "<meta http-equiv=\"refresh\" content=\"\(refreshSeconds);url=\(escape($0))\">"
        } ?? ""
        let html = "<!doctype html><html lang=\"en-GB\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">\(refresh)\n"
            + "<title>\(escape(title)) · Receptor</title><style>\(style)</style></head>\n"
            + "<body><main><h1>\(escape(title))</h1><p>\(bodyHtml)</p></main></body></html>"
        return PhoneHttpResponse.text(
            status: status,
            body: html,
            contentType: PhoneHttpResponse.htmlContentType,
            headers: [
                "Content-Security-Policy": contentSecurityPolicy,
                "X-Frame-Options": "DENY",
                "Referrer-Policy": noReferrer,
            ]
        )
    }

    public static func escape(_ text: String) -> String {
        text.replacingOccurrences(of: "&", with: "&amp;")
            .replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;")
            .replacingOccurrences(of: "\"", with: "&quot;")
            .replacingOccurrences(of: "'", with: "&#39;")
    }
}
