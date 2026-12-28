import { ApprovalField, ApprovalMark } from "../../../src/approval/approval-contract.ts";

const REFRESH_MS = 3000;
const BOX = `input[name="${ApprovalField.Phone}"]`;

function boxes(root: ParentNode): HTMLInputElement[] {
  return [...root.querySelectorAll<HTMLInputElement>(BOX)];
}

function updateChoices(list: HTMLElement, fresh: HTMLElement, edited: boolean, open: boolean | undefined): void {
  const current = new Map(boxes(list).map(box => [box.value, box]));
  const useDefaults = !edited && ![...current.values()].some(box => box.checked);
  const focus = document.activeElement;
  let more = list.querySelector("details");
  const incoming = fresh.querySelector("details");
  if (incoming) {
    if (!more) {
      more = document.createElement("details");
      more.append(incoming.querySelector("summary")!);
      list.append(more);
    }
    more.open = open ?? incoming.open;
  }
  for (const next of boxes(fresh)) {
    const existing = current.get(next.value);
    current.delete(next.value);
    const box = existing ?? next;
    const row = box.closest("label")!;
    if (existing) {
      const body = row.querySelector(".choice-body")!;
      const replacement = next.closest("label")!.querySelector(".choice-body")!;
      if (body.textContent !== replacement.textContent) body.replaceWith(replacement);
      if (useDefaults) box.checked = next.checked;
      box.disabled = next.disabled;
    } else if (!useDefaults) box.checked = false;
    const target = next.closest("details") ? more! : list;
    if (row.parentElement !== target) target.insertBefore(row, target === list ? more : null);
    if (focus === box && !box.disabled && document.activeElement !== box) box.focus({ preventScroll: true });
  }
  for (const box of current.values()) box.closest("label")!.remove();
  if (!incoming) more?.remove();
}

export function watchChoice(form: HTMLElement): void {
  const list = form.querySelector<HTMLElement>(".choice-list")!;
  const button = form.querySelector<HTMLButtonElement>("button[type=submit]")!;
  let edited = false;
  let open: boolean | undefined;
  let refreshing = false;
  function update(): void {
    button.disabled = !boxes(list).some(box => box.checked && !box.disabled);
  }
  async function refresh(): Promise<void> {
    if (document.hidden || refreshing) return;
    refreshing = true;
    try {
      const response = await fetch(location.href, { cache: "no-store", redirect: "manual" });
      if (response.status === 409) {
        for (const box of boxes(list)) box.disabled = true;
        return update();
      }
      if (!response.ok) return;
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      const fresh = page.querySelector<HTMLElement>(`[${ApprovalMark.Choice}] .choice-list`);
      if (fresh) updateChoices(list, fresh, edited, open);
      update();
    } catch {
      console.warn("Phone choices refresh failed");
    } finally {
      refreshing = false;
    }
  }
  form.addEventListener("change", () => { edited = true; update(); });
  list.addEventListener("click", event => {
    if (event.target instanceof HTMLElement && event.target.closest("summary")) {
      open = !list.querySelector("details")?.open;
    }
  });
  window.addEventListener("pageshow", event => { if (event.persisted) void refresh(); });
  document.addEventListener("visibilitychange", refresh);
  setInterval(refresh, REFRESH_MS);
  update();
}
