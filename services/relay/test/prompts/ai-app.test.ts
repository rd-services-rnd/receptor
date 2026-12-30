import { test } from "node:test";
import assert from "node:assert/strict";
import { listAccountConnections, refuseRealServers } from "./ai-app.ts";

test("a run starts only when every account connection shows as off", () => {
  const off = "apps   stable   false\nplugins   stable   false\nremote_plugin   stable   false\nplugin_sharing   stable   true";
  assert.deepEqual(listAccountConnections(off), []);
  assert.deepEqual(listAccountConnections(off.replace("apps   stable   false", "apps   stable   true")), ["apps"]);
  assert.deepEqual(listAccountConnections(off.replace("remote_plugin", "plugin_remote")), ["remote_plugin"]);
});

test("a run that had a server besides the pretend phone is refused", () => {
  refuseRealServers(["receptor", "receptor"]);
  assert.throws(() => refuseRealServers(["receptor", "codex_apps"]), /more than the pretend phone: codex_apps/);
});
