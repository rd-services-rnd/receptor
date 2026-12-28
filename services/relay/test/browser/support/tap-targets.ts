import type { Page } from "playwright-core";

const TAP_SIZE_PX = 44;

export function listCrampedTargets(page: Page): Promise<string[]> {
  return page.evaluate((size) => {
    const scope = document.querySelector("dialog[open]") ?? document.body;
    const targets = [...scope.querySelectorAll<HTMLElement>("a[href], button, select, input:not([type=hidden])")]
      .filter((element) => element.checkVisibility() && !element.matches(".skip"))
      .map((element) => ({ element, area: element.closest<HTMLElement>("label, .row") !== null && element.matches("input, .row-link") ? element.closest<HTMLElement>("label, .row")! : element }))
      .map(({ element, area }) => ({ element, area, box: area.getBoundingClientRect() }));
    return targets.filter(({ area, box }) => {
      if (box.height >= size - 0.5) return false;
      const middle = (box.top + box.bottom) / 2;
      return targets.some((other) => other.area !== area && !other.area.contains(area) && !area.contains(other.area)
        && other.box.left < box.right && other.box.right > box.left && other.box.top < middle + size / 2 - 0.5 && other.box.bottom > middle - size / 2 + 0.5);
    }).map(({ element, box }) => `${element.getAttribute("aria-label") ?? element.innerText} is ${Math.round(box.height)} high with another beside it`);
  }, TAP_SIZE_PX);
}
