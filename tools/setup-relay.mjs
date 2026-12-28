import { createHash, generateKeyPairSync, randomBytes } from "node:crypto";
import { mkdirSync, writeFileSync } from "node:fs";
import { resolve, join } from "node:path";
import { spawnSync } from "node:child_process";
import { homedir } from "node:os";

const [host, mode = "key", ...extra] = process.argv.slice(2);
const validHost = /^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z][a-z0-9-]*[a-z0-9]$/;
if (!host || !validHost.test(host) || !["key", "none"].includes(mode) || extra.length) {
  console.error("Usage: node tools/setup-relay.mjs <hostname> [key|none]");
  process.exit(1);
}

const directory = resolve(homedir(), ".receptor", host);
mkdirSync(resolve(homedir(), ".receptor"), { mode: 0o700, recursive: true });
mkdirSync(directory, { mode: 0o700 });
function save(name, text) {
  writeFileSync(join(directory, name), text + "\n", { mode: 0o600, flag: "wx" });
}

const { publicKey, privateKey } = generateKeyPairSync("ec", { namedCurve: "prime256v1" });
const spki = publicKey.export({ type: "spki", format: "der" });
const access = randomBytes(32).toString("hex");
const digest = createHash("sha256").update(access).digest("hex");
const bindings = {
  PUBLIC_HOST: host,
  OWNER_AUTH: mode,
  RELAY_PUBLIC_KEY: spki.toString("base64"),
  RELAY_NARROW_KEY: privateKey.export({ type: "pkcs8", format: "der" }).toString("base64"),
  GATEWAY_ROUTE_KEY: randomBytes(32).toString("hex"),
  DEVICE_SET_KEY: randomBytes(32).toString("base64url"),
  ...(mode === "key"
    ? { OWNER_KEY_HASH: digest }
    : { SETUP_KEY_HASH: digest }),
};
const link = "app.receptor.broker://relay/v1/" + host + "/" + spki.toString("base64url");
const code = createHash("sha256").update(spki).digest("hex").slice(0, 24).match(/.{4}/g).join(" ");
save("bindings.json", JSON.stringify(bindings));
save(mode === "key" ? "owner-key" : "setup-key", access);
save("link", link);
const qr = spawnSync("qrcode-terminal", [], { input: link + "\n", encoding: "utf8" });
if (qr.status === 0 && qr.stdout.trim()) process.stdout.write(qr.stdout);
else console.error("QR unavailable. Paste the link into Receptor.");
console.log(link);
console.log("Check this code on your phone:", code);
console.log("Saved files in", directory);
