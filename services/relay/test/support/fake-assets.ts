import { CLIENT_FILES_NAME } from "../../src/shared/client-files.ts";

export const SHELL_MARKUP = "<!doctype html><title>Receptor</title><div id=\"app\"></div>";

const FILES: Record<string, string | undefined> = {
  "/dashboard.html": SHELL_MARKUP,
  [`/${CLIENT_FILES_NAME}`]: JSON.stringify({ "approval.js": "/assets/approval-TEST.js" }),
};

export const fakeAssets = {
  fetch: async (url: URL) => {
    const file = FILES[url.pathname];
    return file === undefined ? new Response("Not found", { status: 404 }) : new Response(file);
  },
};
