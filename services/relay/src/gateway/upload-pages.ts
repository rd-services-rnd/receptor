import { buildAuthPage, buildMessagePage, escapeHtml } from "../owner/owner-pages.ts";

const UPLOAD_TITLE = "Send a file to the phone";

export function buildUploadPage(limitText: string): Response {
  return buildAuthPage(200, UPLOAD_TITLE, `<h1>${UPLOAD_TITLE}</h1>
<form method="post" enctype="multipart/form-data"><input type="file" name="file" aria-label="File" required><button class="btn primary">Send</button>
<p class="lead">The link works once. ${escapeHtml(limitText)}</p></form>`);
}

export function buildUploadSentPage(): Response {
  return buildMessagePage(200, "Sent", "The phone has the file. You can close this page.");
}
