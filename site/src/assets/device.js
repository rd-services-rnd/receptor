const agent = navigator.userAgent;
const device = /Android/i.test(agent) ? "android" : /iPhone|iPad|iPod/i.test(agent) ? "iphone" : "computer";
document.documentElement.dataset.device = device;

const deviceSetup = document.getElementById(device);
if (deviceSetup instanceof HTMLDetailsElement && !location.hash) deviceSetup.open = true;

const openHashTarget = () => {
  let id;
  try { id = decodeURIComponent(location.hash.slice(1)); } catch { return; }
  const target = document.getElementById(id);
  if (!target) return;
  let details = target instanceof HTMLDetailsElement ? target : target.parentElement.closest("details");
  let opened = false;
  while (details) {
    details.open = true;
    opened = true;
    details = details.parentElement.closest("details");
  }
  if (opened) requestAnimationFrame(() => target.scrollIntoView());
};
window.addEventListener("hashchange", openHashTarget);
document.addEventListener("click", (event) => {
  const link = event.target.closest("a[href]");
  if (link && link.origin === location.origin && link.pathname === location.pathname && link.hash && link.hash === location.hash) openHashTarget();
});
openHashTarget();

const canonical = document.querySelector('link[rel="canonical"]');
if (canonical) {
  const page = new URL(canonical.href);
  const normalise = (path) => path.replace(/\/+$/, "") || "/";
  document.querySelectorAll(".site-header nav a, .site-header .header-install").forEach((link) => {
    const destination = new URL(link.href);
    if (page.hostname === "docs.receptor.sh" && destination.hostname === "docs.receptor.sh") {
      link.setAttribute("aria-current", normalise(page.pathname) === "/" ? "page" : "location");
    } else if (page.origin === destination.origin && normalise(page.pathname) === normalise(destination.pathname)) {
      link.setAttribute("aria-current", "page");
    }
  });
}

const menu = document.querySelector(".global-menu");
if (menu instanceof HTMLDetailsElement) {
  const narrow = window.matchMedia("(max-width: 760px)");
  const setMenuForWidth = () => { menu.open = !narrow.matches; };
  setMenuForWidth();
  narrow.addEventListener("change", setMenuForWidth);
  document.addEventListener("click", (event) => {
    if (narrow.matches && !menu.contains(event.target)) menu.open = false;
  });
  menu.addEventListener("focusout", (event) => {
    if (narrow.matches && !menu.contains(event.relatedTarget)) menu.open = false;
  });
  document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && narrow.matches && menu.open) {
      menu.open = false;
      menu.querySelector("summary").focus();
    }
  });
}

document.querySelectorAll(".demo-panel a picture img").forEach((image) => {
  const updateScreenshotLink = () => {
    if (image.currentSrc) image.closest("a").href = image.currentSrc;
  };
  image.addEventListener("load", updateScreenshotLink);
  if (image.complete) updateScreenshotLink();
});
