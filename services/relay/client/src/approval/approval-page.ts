import { ApiPath } from "../../../src/api/owner-api.ts";
import { type ApprovalCheckReply, type ApprovalCheckRequest, ApprovalField, ApprovalMark, toTimeLeftText } from "../../../src/approval/approval-contract.ts";

const PAUSE_MS = 1000;
const RETRY_MS = 3000;

function findMarked<T extends HTMLElement = HTMLElement>(mark: ApprovalMark, root: ParentNode = document): T | null {
  return root.querySelector<T>(`[${mark}]`);
}

function wait(ms: number): Promise<void> {
  return new Promise((resolve) => { setTimeout(resolve, ms); });
}

function watchChoice(form: HTMLElement): void {
  const boxes = [...form.querySelectorAll<HTMLInputElement>(`input[name="${ApprovalField.Phone}"]`)];
  const button = form.querySelector<HTMLButtonElement>("button[type=submit]");
  const update = () => { if (button) button.disabled = !boxes.some(({ checked }) => checked); };
  form.addEventListener("change", update);
  window.addEventListener("pageshow", update);
  update();
}

async function askRelay(step: string): Promise<ApprovalCheckReply | "signed-out" | "unanswered"> {
  try {
    const request: ApprovalCheckRequest = { step };
    const reply = await fetch(ApiPath.CheckApproval, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(request) });
    if (reply.status === 401) return "signed-out";
    return reply.ok ? await reply.json() as ApprovalCheckReply : "unanswered";
  } catch {
    console.warn("Approval check unanswered");
    return "unanswered";
  }
}

function show(root: HTMLElement, reply: Extract<ApprovalCheckReply, { kind: "waiting" }>): void {
  const number = findMarked(ApprovalMark.Number, root);
  const shown = number?.querySelector(".match");
  if (number && shown && reply.matchNumber !== null) {
    if (shown.textContent !== reply.matchNumber) shown.textContent = reply.matchNumber;
    number.hidden = false;
  }
  const notice = findMarked(ApprovalMark.Notice, root);
  if (!notice) return;
  if (notice.textContent !== (reply.notice ?? "")) notice.textContent = reply.notice ?? "";
  notice.hidden = reply.notice === null;
}

function countDown(root: HTMLElement): (secondsLeft: number) => void {
  const text = findMarked(ApprovalMark.Seconds, root);
  let endsAtMs = Date.now() + Number(text?.getAttribute(ApprovalMark.Seconds) ?? 0) * 1000;
  const update = () => { if (text) text.textContent = toTimeLeftText(Math.max(0, Math.ceil((endsAtMs - Date.now()) / 1000))); };
  setInterval(update, 1000);
  return (secondsLeft) => {
    endsAtMs = Date.now() + secondsLeft * 1000;
    update();
  };
}

function returnToApp(callback: string): void {
  const approved = findMarked<HTMLTemplateElement>(ApprovalMark.Approved);
  const card = document.querySelector("main");
  if (approved && card) {
    const page = approved.content;
    findMarked<HTMLAnchorElement>(ApprovalMark.Return, page)?.setAttribute("href", callback);
    const title = page.querySelector("h1");
    document.title = document.title.replace(/^.* · /, `${title?.textContent ?? ""} · `);
    card.replaceChildren(...card.querySelectorAll(".brand"), page);
    title?.focus();
  }
  location.replace(callback);
}

async function watchApproval(root: HTMLElement): Promise<void> {
  const step = root.getAttribute(ApprovalMark.Step) ?? "";
  const setSecondsLeft = countDown(root);
  const manual = findMarked(ApprovalMark.Manual);
  if (manual) manual.hidden = true;
  for (;;) {
    const startedMs = Date.now();
    const reply = await askRelay(step);
    if (reply === "signed-out") return location.reload();
    if (reply === "unanswered") {
      await wait(RETRY_MS);
      continue;
    }
    if (reply.kind === "moved") return location.replace(reply.location);
    if (reply.kind === "approved") return returnToApp(reply.callback);
    show(root, reply);
    setSecondsLeft(reply.secondsLeft);
    await wait(Math.max(0, PAUSE_MS - (Date.now() - startedMs)));
  }
}

const choice = findMarked(ApprovalMark.Choice);
if (choice) watchChoice(choice);
const approval = findMarked(ApprovalMark.Step);
if (approval) void watchApproval(approval);
const back = findMarked<HTMLAnchorElement>(ApprovalMark.Return);
if (back) location.replace(back.href);
