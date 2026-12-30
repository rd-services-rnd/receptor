import { watchChoice } from "./phone-choices.ts";
import { ApiPath } from "../../../src/api/owner-api.ts";
import { type ApprovalCheckReply, type ApprovalCheckRequest, ApprovalMark, toTimeLeftText } from "../../../src/approval/approval-contract.ts";

const PAUSE_MS = 1000;
const RETRY_MS = 3000;

function findMarked<T extends HTMLElement = HTMLElement>(mark: ApprovalMark, root: ParentNode = document): T | null {
  return root.querySelector<T>(`[${mark}]`);
}

function wait(ms: number): Promise<void> {
  return new Promise((resolve) => {
    const end = () => {
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", endIfShown);
      resolve();
    };
    const endIfShown = () => { if (!document.hidden) end(); };
    const timer = setTimeout(end, ms);
    document.addEventListener("visibilitychange", endIfShown);
  });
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
  const number = findMarked(ApprovalMark.Number, root);
  let endsAtMs = Date.now() + Number(text?.getAttribute(ApprovalMark.Seconds) ?? 0) * 1000;
  const update = () => {
    const secondsLeft = Math.max(0, Math.ceil((endsAtMs - Date.now()) / 1000));
    if (text) text.textContent = toTimeLeftText(secondsLeft);
    if (number && secondsLeft === 0) number.hidden = true;
  };
  setInterval(update, 1000);
  document.addEventListener("visibilitychange", update);
  return (secondsLeft) => {
    endsAtMs = Date.now() + secondsLeft * 1000;
    update();
  };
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
    show(root, reply);
    setSecondsLeft(reply.secondsLeft);
    await wait(Math.max(0, PAUSE_MS - (Date.now() - startedMs)));
  }
}

const choice = findMarked(ApprovalMark.Choice);
if (choice) watchChoice(choice);
const approval = findMarked(ApprovalMark.Step);
if (approval) void watchApproval(approval);
const finish = findMarked<HTMLFormElement>(ApprovalMark.Finish);
if (finish) finish.requestSubmit(finish.querySelector("button"));
const back = findMarked(ApprovalMark.Return);
if (back instanceof HTMLAnchorElement) location.replace(back.href);
if (back instanceof HTMLFormElement) back.requestSubmit();
