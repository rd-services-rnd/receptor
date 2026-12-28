import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { chromium } from "playwright-core";
import { serve } from "./serve-build.mjs";

const [site] = process.argv.slice(2);
const widths = [360, 390, 430];
const themes = ["light", "dark"];
const tolerancePx = 2;
const squareTolerancePx = 0.5;
const viewportHeightPx = 760;
const cropMarginPx = 16;
const cropMaxHeightPx = 1200;
const outDir = join(site, "dist-chrome");

const measure = ([header, items, disclosure]) => {
  const box = (element) => {
    const rect = element.getBoundingClientRect();
    return { top: rect.top, bottom: rect.bottom, left: rect.left, right: rect.right, height: rect.height, middle: rect.top + rect.height / 2 };
  };
  const found = items.map((selector) => [selector, document.querySelector(selector)]);
  const summary = document.querySelector(disclosure);
  const chevron = summary && getComputedStyle(summary, "::after");
  const text = summary && document.createRange();
  if (text) text.selectNodeContents(summary);
  return {
    touch: parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--touch")),
    overflow: document.documentElement.scrollWidth - innerWidth,
    viewport: innerWidth,
    header: box(document.querySelector(header)),
    items: found.map(([selector, element]) => ({ selector, box: element ? box(element) : null })),
    marker: summary ? getComputedStyle(summary).listStyleType : null,
    chevron: chevron
      ? {
          content: chevron.content,
          width: parseFloat(chevron.width),
          height: parseFloat(chevron.height),
          strokes: [chevron.borderRightWidth, chevron.borderBottomWidth].map(parseFloat),
          rotate: chevron.rotate,
        }
      : null,
    summary: summary ? box(summary) : null,
    summaryText: text ? box(text) : null,
  };
};

function check(errors, label, result, { centred, minimumHeight }) {
  if (result.overflow > 0) errors.push(`${label}: page scrolls sideways by ${result.overflow}px`);
  const present = result.items.filter((item) => item.box && item.box.height > 0);
  for (const item of result.items) if (!item.box || item.box.height === 0) errors.push(`${label}: ${item.selector} is missing`);
  for (const item of present) {
    if (item.box.left < 0 || item.box.right > result.viewport) errors.push(`${label}: ${item.selector} leaves the viewport`);
    if (item.box.top < result.header.top - tolerancePx || item.box.bottom > result.header.bottom + tolerancePx) errors.push(`${label}: ${item.selector} leaves the header`);
  }
  for (const selector of minimumHeight) {
    const item = present.find((candidate) => candidate.selector === selector);
    if (item && item.box.height < result.touch) errors.push(`${label}: ${selector} is ${item.box.height}px tall, under the ${result.touch}px touch target`);
  }
  const middles = present.filter((item) => centred.includes(item.selector)).map((item) => item.box.middle);
  if (middles.length && Math.max(...middles) - Math.min(...middles) > tolerancePx) errors.push(`${label}: ${centred.join(", ")} are not centred on one line`);
  for (let index = 1; index < present.length; index += 1) {
    if (present[index].box.left < present[index - 1].box.right - tolerancePx) errors.push(`${label}: ${present[index - 1].selector} overlaps ${present[index].selector}`);
  }
  if (result.summary) {
    if (result.marker !== "none") errors.push(`${label}: disclosure shows the browser's own marker`);
    if (!result.chevron || result.chevron.width <= 0 || Math.abs(result.chevron.width - result.chevron.height) > squareTolerancePx) errors.push(`${label}: disclosure chevron is not a square icon box`);
    if (result.chevron && result.chevron.content !== '""') errors.push(`${label}: disclosure chevron is drawn with text ${result.chevron.content}`);
    if (result.chevron && !result.chevron.strokes.every((stroke) => stroke > 0)) errors.push(`${label}: disclosure chevron has no stroke`);
    if (Math.abs(result.summary.middle - result.summaryText.middle) > tolerancePx) errors.push(`${label}: disclosure text is off centre`);
  }
}

function checkMenu(errors, label, menu) {
  if (!menu.visible) {
    errors.push(`${label}: menu did not open`);
    return;
  }
  if (menu.box.left < 0 || menu.box.right > menu.viewport) errors.push(`${label}: open menu leaves the viewport`);
  const short = menu.links.filter((link) => link.height < menu.touch);
  if (short.length) errors.push(`${label}: ${short.length} menu links are under the ${menu.touch}px touch target, the shortest ${Math.min(...short.map((link) => link.height))}px`);
  for (let index = 1; index < menu.links.length; index += 1) {
    if (menu.links[index].top < menu.links[index - 1].bottom - tolerancePx) errors.push(`${label}: menu links overlap`);
  }
}

const readMenu = (selector) => {
  const nav = document.querySelector(selector);
  const rect = nav.getBoundingClientRect();
  return {
    touch: parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--touch")),
    visible: rect.height > 0 && getComputedStyle(nav).visibility !== "hidden",
    viewport: innerWidth,
    box: { left: rect.left, right: rect.right },
    links: [...nav.querySelectorAll("a")].map((link) => link.getBoundingClientRect()).map((link) => ({ top: link.top, bottom: link.bottom, height: link.height })),
  };
};

const pages = [
  {
    name: "site",
    root: "dist",
    header: ".site-header",
    items: [".site-header .brand", ".site-header .global-menu summary", ".site-header .header-install"],
    centred: [".site-header .brand", ".site-header .global-menu summary", ".site-header .header-install"],
    minimumHeight: [".site-header .global-menu summary", ".site-header .header-install"],
    disclosure: ".site-header .global-menu summary",
    menu: ".site-header .global-menu nav",
  },
  {
    name: "docs",
    root: "dist-docs",
    header: ".docs-header",
    items: [".docs-header .brand", ".docs-header > span", ".docs-header .docs-home", ".docs-header .docs-search-open"],
    centred: [".docs-header .brand", ".docs-header > span", ".docs-header .docs-home", ".docs-header .docs-search-open"],
    minimumHeight: [".docs-header .docs-search-open"],
    disclosure: ".docs-mobile > summary",
    menu: ".docs-mobile nav",
  },
];

mkdirSync(outDir, { recursive: true });
const servers = Object.fromEntries(await Promise.all(["dist", "dist-docs"].map(async (root) => [root, await serve(join(site, root))])));
const browser = await chromium.launch();
const errors = [];
try {
  for (const width of widths) {
    for (const theme of themes) {
      const context = await browser.newContext({ viewport: { width, height: viewportHeightPx }, colorScheme: theme, deviceScaleFactor: 2, isMobile: true, hasTouch: true });
      const page = await context.newPage();
      for (const target of pages) {
        const label = `${target.name} ${width} ${theme}`;
        await page.goto(`http://127.0.0.1:${servers[target.root].address().port}/`, { waitUntil: "load" });
        await page.evaluate(() => document.fonts.ready);
        const header = await page.locator(target.header).boundingBox();
        const crop = { x: 0, y: 0, width, height: Math.ceil(header.y + header.height) };
        const closed = await page.evaluate(measure, [target.header, target.items, target.disclosure]);
        check(errors, `${label} closed`, closed, target);
        await page.screenshot({ path: join(outDir, `${target.name}-${width}-${theme}-closed.png`), clip: crop });
        await page.locator(target.disclosure).click();
        const open = await page.evaluate(measure, [target.header, target.items, target.disclosure]);
        check(errors, `${label} open`, open, target);
        if (closed.chevron?.rotate === open.chevron?.rotate) errors.push(`${label}: disclosure chevron does not turn when open`);
        checkMenu(errors, `${label} open`, await page.evaluate(readMenu, target.menu));
        const menu = await page.locator(target.menu).boundingBox();
        await page.screenshot({ path: join(outDir, `${target.name}-${width}-${theme}-open.png`), clip: { x: 0, y: 0, width, height: Math.min(Math.ceil(menu.y + menu.height) + cropMarginPx, cropMaxHeightPx) } });
      }
      await context.close();
    }
  }
} finally {
  await browser.close();
  for (const server of Object.values(servers)) server.close();
}
if (errors.length) {
  console.error(errors.join("\n"));
  process.exit(1);
}
console.log(`Mobile chrome checks passed; header crops in ${outDir}`);
