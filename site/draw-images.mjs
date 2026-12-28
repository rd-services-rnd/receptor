import { chromium } from "playwright-core";
import { readdirSync, readFileSync, writeFileSync } from "node:fs";
import { basename, join } from "node:path";
import { crc32 } from "node:zlib";

const source = join(import.meta.dirname, "src");
const typeface = "Google Sans";
const card = { width: 1200, height: 630 };
const signatureBytes = 8;
const headerChunkBytes = 25;

const read = (...path) => readFileSync(join(source, ...path), "utf8");
const escape = (text) => text.replace(/&/g, "&amp;").replace(/</g, "&lt;");
const toDataAddress = (type, bytes) => `data:${type};base64,${Buffer.from(bytes).toString("base64")}`;

function addTitle(png, title) {
  const body = Buffer.from(`tEXtTitle\0${title}`, "latin1");
  const chunk = Buffer.alloc(body.length + 8);
  chunk.writeUInt32BE(body.length - 4, 0);
  body.copy(chunk, 4);
  chunk.writeUInt32BE(crc32(body), body.length + 4);
  const position = signatureBytes + headerChunkBytes;
  return Buffer.concat([png.subarray(0, position), chunk, png.subarray(position)]);
}

function buildIco(images) {
  const header = Buffer.alloc(6 + images.length * 16);
  header.writeUInt16LE(1, 2);
  header.writeUInt16LE(images.length, 4);
  let offset = header.length;
  images.forEach(({ size, png }, index) => {
    const entry = 6 + index * 16;
    header.writeUInt8(size, entry);
    header.writeUInt8(size, entry + 1);
    header.writeUInt16LE(1, entry + 4);
    header.writeUInt16LE(32, entry + 6);
    header.writeUInt32LE(png.length, entry + 8);
    header.writeUInt32LE(offset, entry + 12);
    offset += png.length;
  });
  return Buffer.concat([header, ...images.map(({ png }) => png)]);
}

async function requireTypeface(page) {
  const session = await page.context().newCDPSession(page);
  await session.send("DOM.enable");
  await session.send("CSS.enable");
  const { root } = await session.send("DOM.getDocument");
  const { nodeId } = await session.send("DOM.querySelector", { nodeId: root.nodeId, selector: "h1" });
  const { fonts } = await session.send("CSS.getPlatformFontsForNode", { nodeId });
  if (!fonts.every(({ familyName }) => familyName === typeface)) {
    throw new Error(`Install ${typeface} first. The card was drawn in ${fonts.map(({ familyName }) => familyName)}`);
  }
}

async function drawCard(page, { file, site, title, capture = "" }) {
  const content = read("social-card.html")
    .replace("{{styles}}", () => read("assets/site.css"))
    .replace("{{mark}}", () => read("partials/mark.svg"))
    .replace("{{site}}", () => escape(site))
    .replace("{{title}}", () => escape(title))
    .replace("{{capture}}", () => capture);
  await page.setViewportSize(card);
  await page.setContent(content, { waitUntil: "load" });
  await requireTypeface(page);
  writeFileSync(join(source, file), addTitle(await page.screenshot(), title));
}

async function drawIcon(page, size, svg) {
  await page.setViewportSize({ width: size, height: size });
  await page.setContent(`<style>body { margin: 0 } svg { display: block; width: ${size}px }</style>${svg}`);
  return page.screenshot({ omitBackground: true });
}

const browser = await chromium.launch();
const page = await browser.newPage({ colorScheme: "light" });

const homeTitle = read("pages/index.html").match(/<h1>(.*?)<\/h1>/)[1];
const phone = toDataAddress("image/webp", readFileSync(join(source, "assets/media/risk/home.webp")));
await drawCard(page, { file: "assets/social/receptor.png", site: "Receptor", title: homeTitle, capture: `<div class="capture"><img src="${phone}" alt=""></div>` });
for (const guide of readdirSync(join(source, "docs")).filter((name) => name !== "404.html")) {
  const title = read("docs", guide).match(/^title: (.*)$/m)[1];
  await drawCard(page, { file: `docs-social/${basename(guide, ".html")}.png`, site: "Receptor docs", title });
}

const mark = read("assets/favicon.svg");
const icons = [];
for (const size of [16, 32, 48]) icons.push({ size, png: await drawIcon(page, size, mark) });
writeFileSync(join(source, "assets/favicon.ico"), buildIco(icons));
writeFileSync(join(source, "assets/favicon-48.png"), icons.at(-1).png);
writeFileSync(join(source, "assets/apple-touch-icon.png"), await drawIcon(page, 180, mark.replace(' rx="24"', "")));
await browser.close();
