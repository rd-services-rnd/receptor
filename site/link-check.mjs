import { readdirSync } from "node:fs";
import { join } from "node:path";
import { chromium } from "playwright-core";
import { serve } from "./serve-build.mjs";

const [site] = process.argv.slice(2);
const roots = ["dist", "dist-docs"];
const themes = ["light", "dark"];
const minimumTextContrast = 4.5;
const minimumCueContrast = 3;
const minimumSentenceLinks = 80;
const minimumOnwardLinks = 15;
const targetWidths = [390, 1280];
const targetTolerancePx = 0.5;

const readLinks = () => {
  const canvas = Object.assign(document.createElement("canvas"), { width: 1, height: 1 }).getContext("2d", { willReadFrequently: true });
  const paint = (colours) => {
    canvas.fillStyle = "#fff";
    canvas.fillRect(0, 0, 1, 1);
    for (const colour of colours) {
      if (!CSS.supports("color", colour)) throw new Error(`Unreadable colour: "${colour}"`);
      canvas.fillStyle = colour;
      canvas.fillRect(0, 0, 1, 1);
    }
    return [...canvas.getImageData(0, 0, 1, 1).data].slice(0, 3);
  };
  const luminance = (rgb) => {
    const [red, green, blue] = rgb.map((value) => value / 255).map((value) => (value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4));
    return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
  };
  const contrast = (first, second) => {
    const [dark, light] = [luminance(first), luminance(second)].sort((a, b) => a - b);
    return (light + 0.05) / (dark + 0.05);
  };
  const listBackgrounds = (element) => {
    const layers = [];
    for (let node = element; node; node = node.parentElement) layers.unshift(getComputedStyle(node).backgroundColor);
    return layers;
  };
  const measure = (link) => {
    const layers = listBackgrounds(link);
    const background = paint(layers);
    const on = (colour) => paint([...layers, colour]);
    const style = getComputedStyle(link);
    const words = on(getComputedStyle(link.parentElement).color);
    const siteLink = on(getComputedStyle(document.documentElement).getPropertyValue("--link").trim());
    return {
      text: contrast(on(style.color), background),
      words: contrast(on(style.color), words),
      line: style.textDecorationLine === "underline" ? contrast(on(style.textDecorationColor), background) : 1,
      isSiteLinkColour: on(style.color).join() === siteLink.join(),
      siteLinkText: contrast(siteLink, background),
      siteLinkWords: contrast(siteLink, words),
    };
  };
  const readFocus = (link) => {
    link.focus();
    const style = getComputedStyle(link);
    return {
      isShown: link.matches(":focus-visible") && style.outlineStyle !== "none" && parseFloat(style.outlineWidth) >= 2,
      hasFullLine: style.textDecorationLine === "underline" && style.textDecorationColor === style.color,
    };
  };
  document.querySelectorAll("details").forEach((details) => (details.open = true));
  return [...document.querySelectorAll("a")]
    .filter((link) => link.textContent.trim())
    .map((link) => {
      const isContent = Boolean(link.closest("main")) && !link.closest("nav") && !link.querySelector("img, picture");
      const treatment = !isContent ? "plain" : link.matches(".button") ? "button" : link.matches(".link-onward") ? "onward" : "sentence";
      return { label: link.textContent.trim().replace(/\s+/g, " "), treatment, ...measure(link), focus: link.getClientRects().length ? readFocus(link) : null };
    });
};

const readTargets = () => {
  document.querySelectorAll("details").forEach((details) => (details.open = true));
  const readBox = (element) => {
    const rect = element.getBoundingClientRect();
    const grown = element.matches(".link-onward") ? Math.max(0, parseFloat(getComputedStyle(element, "::before").height) - rect.height) / 2 : 0;
    return { top: rect.top - grown, bottom: rect.bottom + grown, left: rect.left, right: rect.right };
  };
  const targets = [...document.querySelectorAll("main a, main button, main summary")]
    .filter((element) => element.getClientRects().length)
    .map((element) => ({ label: element.textContent.trim(), isOnward: element.matches(".link-onward"), box: readBox(element) }));
  return { touch: parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--touch")), targets };
};

function listTargetErrors({ touch, targets }) {
  const overlaps = (first, second) =>
    Math.min(first.right, second.right) - Math.max(first.left, second.left) > targetTolerancePx && Math.min(first.bottom, second.bottom) - Math.max(first.top, second.top) > targetTolerancePx;
  return targets.filter((target) => target.isOnward).flatMap((target) => {
    const height = target.box.bottom - target.box.top;
    const neighbours = targets.filter((other) => other !== target && overlaps(target.box, other.box));
    return [
      ...(height < touch - targetTolerancePx ? [`"${target.label}": its target is ${height}px tall, under ${touch}px`] : []),
      ...neighbours.map((other) => `"${target.label}": its target overlaps "${other.label}"`),
    ];
  });
}

function listErrors(link) {
  const errors = [];
  if (link.text < minimumTextContrast) errors.push(`text is ${link.text.toFixed(2)}:1 on its background, under ${minimumTextContrast}:1`);
  if (link.treatment === "sentence" && Math.max(link.words, link.line) < minimumCueContrast) {
    errors.push(`nothing tells it from the words around it: colour ${link.words.toFixed(2)}:1, underline ${link.line.toFixed(2)}:1, and one must reach ${minimumCueContrast}:1`);
  }
  if (link.focus && !link.focus.isShown) errors.push("keyboard focus shows no outline");
  if (link.focus && ["sentence", "onward"].includes(link.treatment) && !link.focus.hasFullLine) errors.push("keyboard focus shows no full underline");
  return errors;
}

const isLowContrast = (link) => ["sentence", "onward"].includes(link.treatment) && !link.isSiteLinkColour;
const needsLowContrast = (link) => link.siteLinkText < minimumTextContrast || (link.treatment === "sentence" && link.siteLinkWords < minimumCueContrast);
const lowest = (links, key) => Math.min(...links.map((link) => link[key])).toFixed(2);

async function checkHover(page, theme) {
  await page.goto(getAddress("dist", "security.html"), { waitUntil: "load" });
  for (const selector of ["main p a:not([class])", ".link-onward"]) {
    const link = page.locator(selector).first();
    await link.hover();
    if (!(await link.evaluate((element) => getComputedStyle(element).textDecorationLine === "underline" && getComputedStyle(element).textDecorationColor === getComputedStyle(element).color))) {
      errors.push(`dist/security.html ${theme}: ${selector} shows no full underline on hover`);
    }
  }
}

async function checkTargets(page, width) {
  await page.setViewportSize({ width, height: 900 });
  let onwardCount = 0;
  for (const { root, file } of pages) {
    await page.goto(getAddress(root, file), { waitUntil: "load" });
    const result = await page.evaluate(readTargets);
    onwardCount += result.targets.filter((target) => target.isOnward).length;
    errors.push(...listTargetErrors(result).map((error) => `${root}/${file} at ${width}px ${error}`));
  }
  if (onwardCount < minimumOnwardLinks) errors.push(`${width}px: found ${onwardCount} links standing alone; has the page markup moved?`);
}

const errors = [];
const links = [];
const pages = roots.flatMap((root) => readdirSync(join(site, root)).filter((name) => name.endsWith(".html")).map((file) => ({ root, file })));
const servers = Object.fromEntries(await Promise.all(roots.map(async (root) => [root, await serve(join(site, root))])));
const getAddress = (root, name) => `http://127.0.0.1:${servers[root].address().port}/${name}`;
const browser = await chromium.launch();
try {
  for (const theme of themes) {
    const page = await browser.newPage({ colorScheme: theme, reducedMotion: "reduce" });
    for (const { root, file } of pages) {
      await page.goto(getAddress(root, file), { waitUntil: "load" });
      await page.keyboard.press("Tab");
      for (const link of await page.evaluate(readLinks)) links.push({ theme, page: `${root}/${file}`, ...link });
    }
    await checkHover(page, theme);
    await page.close();
  }
  const page = await browser.newPage({ reducedMotion: "reduce" });
  for (const width of targetWidths) await checkTargets(page, width);
} finally {
  await browser.close();
  for (const server of Object.values(servers)) server.close();
}

for (const link of links) errors.push(...listErrors(link).map((error) => `${link.page} ${link.theme} "${link.label}": ${error}`));
const lowContrast = new Map();
for (const link of links.filter(isLowContrast)) {
  const name = `${link.page} "${link.label}"`;
  lowContrast.set(name, (lowContrast.get(name) ?? false) || needsLowContrast(link));
}
for (const [name, isNeeded] of lowContrast) if (!isNeeded) errors.push(`${name}: uses the low-contrast link colour where the site's link colour passes`);
for (const theme of themes) {
  const sentences = links.filter((link) => link.theme === theme && link.treatment === "sentence");
  if (sentences.length < minimumSentenceLinks) errors.push(`${theme}: found ${sentences.length} links in sentences; has the page markup moved?`);
  const plain = sentences.filter((link) => !isLowContrast(link));
  const underlined = sentences.filter(isLowContrast);
  console.log(
    `${theme}: ${links.filter((link) => link.theme === theme).length} links, lowest text contrast ${lowest(links.filter((link) => link.theme === theme), "text")}; ` +
      `${plain.length} in sentences by colour alone, lowest ${lowest(plain, "text")} on the background and ${lowest(plain, "words")} from the words; ` +
      `${underlined.length} with the low-contrast colour and underline, lowest ${lowest(underlined, "text")} and underline ${lowest(underlined, "line")}`,
  );
}
console.log(`Low-contrast links:\n${[...lowContrast.keys()].map((name) => `  ${name}`).join("\n")}`);
if (errors.length) {
  console.error(errors.join("\n"));
  process.exit(1);
}
console.log("Link contrast and target checks passed");
