import { AUTHORIZE_WAIT_PATH } from "../gateway/gateway-path.ts";
import { AUTH_FRAME, buildAuthPage, buildMessagePage, escapeHtml, type PageFrame } from "../owner/owner-pages.ts";
import { ApprovalAction, ApprovalField, ApprovalMark, toTimeLeftText } from "./approval-contract.ts";
import type { ApprovalStep } from "./approval-flow.ts";
import { toReasonText } from "./approval-reason.ts";
import type { ChoosablePhone } from "./choosable-phones.ts";
import { type ReturnForm, toReturnForm } from "./return-form.ts";
import type { Platform } from "./page-platform.ts";

const APPROVAL_STYLE = `
.lead b{font-weight:500;color:var(--text)}
.choice input[type=checkbox]{flex:none;width:20px;height:20px;margin:0 4px;accent-color:var(--ink);cursor:pointer}
.btn:disabled{cursor:default;opacity:.55}
.choice:has(:disabled){background:transparent;cursor:default}
.choice:has(:disabled) .choice-title{color:var(--text2)}
.choice input:disabled{cursor:default}
.match{margin:0 0 18px;text-align:center;font-size:34px;line-height:40px;font-weight:500;letter-spacing:.14em}
.places{list-style:none;margin:18px 0 0;padding:0}
.places .choice{cursor:default}.places .choice:hover{background:transparent}
.places .choice-body{flex-direction:row;justify-content:space-between;gap:12px;align-items:baseline}
.status-row{margin-bottom:0}
.actions{margin-top:18px}.actions form{width:100%}
.warning{margin:0 0 18px;padding:11px 14px;border:1px solid var(--edge);border-radius:10px}`;

const APPROVED_TITLE = "Approved";
const OWN_FORMS = "form-action 'self'";
const WEB_FORMS = "form-action https:";
const OPEN_APP_ADDRESS = "app.receptor.broker://relay";

export interface ApprovalPhone {
  id: string;
  name: string;
  platform?: Platform;
}

export interface ApprovalView {
  appName: string;
  appHost: string | null;
  script: string | null;
  nonce: string;
  step: Exclude<ApprovalStep, { kind: "choose" }>;
  phones: ApprovalPhone[];
  approvedIds: string[];
  isAdding: boolean;
  pagePlatform: Platform | null;
  nowMs: number;
}

export interface ChoiceView extends Pick<ApprovalView, "appName" | "appHost" | "script"> {
  action: string;
  phones: ChoosablePhone[];
  selectedIds: string[];
  notice: string | null;
  adding: { nonce: string } | null;
}

function buildFrame(script: string | null): PageFrame {
  return { ...AUTH_FRAME, policy: script === null ? AUTH_FRAME.policy : `${AUTH_FRAME.policy}; script-src 'self'; connect-src 'self'`, style: AUTH_FRAME.style + APPROVAL_STYLE };
}

function buildApprovalPage(status: number, title: string, body: string, script: string | null, frame = buildFrame(script)): Response {
  const tag = script === null ? "" : `<script src="${escapeHtml(script)}" type="module"></script>`;
  return buildAuthPage(status, title, `<h1>${escapeHtml(title)}</h1>${body}${tag}`, frame);
}

function buildAppText({ appName, appHost }: Pick<ApprovalView, "appName" | "appHost">): string {
  const host = appHost === null || appHost === appName ? "" : ` (${escapeHtml(appHost)})`;
  return `<b><bdi>${escapeHtml(appName)}</bdi></b>${host}`;
}

function buildHidden(name: string, value: string): string {
  return `<input type="hidden" name="${escapeHtml(name)}" value="${escapeHtml(value)}">`;
}

function buildActionForm(nonce: string, action: ApprovalAction, label: string, look: "btn" | "btn primary", mark = ""): string {
  return `<form method="post" action="${AUTHORIZE_WAIT_PATH}"${mark}>${buildHidden(ApprovalField.Step, nonce)}<button class="${look}" name="${ApprovalField.Action}" value="${action}">${escapeHtml(label)}</button></form>`;
}

function buildNotice(text: string | null): string {
  return `<p class="warning" role="status" ${ApprovalMark.Notice}${text === null ? " hidden" : ""}>${escapeHtml(text ?? "")}</p>`;
}

export function buildChoicePage(status: number, view: ChoiceView): Response {
  const { phones, notice, adding, action, script } = view;
  const title = adding === null ? "Choose phones" : "Add a phone";
  const listed = phones.filter(({ isUnderMore }) => !isUnderMore);
  const more = phones.filter(({ isUnderMore }) => isUnderMore);
  const rows = listed.map((phone) => buildChoice(phone, view)).join("") + (more.length === 0 ? ""
    : `<details${listed.length === 0 ? " open" : ""}><summary class="choice">More phones</summary>${more.map((phone) => buildChoice(phone, view)).join("")}</details>`);
  const step = adding === null ? "" : buildHidden(ApprovalField.Step, adding.nonce) + buildHidden(ApprovalField.Action, ApprovalAction.Choose);
  const form = `<form method="post" action="${escapeHtml(action)}" ${ApprovalMark.Choice}>${step}<div class="choice-list">${rows}</div><button type="submit" class="btn primary">Continue</button></form>`;
  const cancel = adding === null ? "" : `<div class="actions">${buildActionForm(adding.nonce, ApprovalAction.Cancel, "Cancel", "btn")}</div>`;
  const lead = phones.length === 0 ? "No other phones." : `${buildAppText(view)} wants to connect. Choose the phones it can use, then approve on each one.`;
  return buildApprovalPage(status, title, `<p class="lead">${lead}</p>${notice === null ? "" : buildNotice(notice)}${phones.length === 0 ? "" : form}${cancel}`, script);
}

function buildChoice({ id, name, state, canJoin }: ChoosablePhone, { selectedIds }: ChoiceView): string {
  const mark = canJoin ? selectedIds.includes(id) ? " checked" : "" : " disabled";
  return `<label class="choice"><input type="checkbox" name="${ApprovalField.Phone}" value="${escapeHtml(id)}"${mark}>
<span class="choice-body"><span class="choice-title">${escapeHtml(name)}</span><span class="choice-sub">${escapeHtml(state)}</span></span></label>`;
}

export function buildStepPage(view: ApprovalView): Response {
  const { step, script } = view;
  const { title, body } = STEP_PARTS[step.kind](view as never);
  return buildApprovalPage(200, title, body + buildPlaces(view) + buildExit(view), script);
}

interface StepParts {
  title: string;
  body: string;
}

type ViewOf<K extends ApprovalStep["kind"]> = ApprovalView & { step: Extract<ApprovalStep, { kind: K }> };

const STEP_PARTS: { [K in ApprovalView["step"]["kind"]]: (view: ViewOf<K>) => StepParts } = {
  ask: buildAskParts,
  wait: buildWaitParts,
  finish: ({ nonce }) => ({ title: APPROVED_TITLE, body: buildActionForm(nonce, ApprovalAction.Finish, "Finish", "btn primary", ` ${ApprovalMark.Finish}`) }),
};

function buildAskParts({ nonce, phones, step: { phoneId, failure } }: ViewOf<"ask">): StepParts {
  const name = getName(phones, phoneId);
  if (failure === null) return { title: `Next: ${name}`, body: buildActionForm(nonce, ApprovalAction.Ask, "Continue", "btn primary") };
  const text = `<p class="lead" data-reason="${failure.reason}">${escapeHtml(toReasonText(failure.reason, name))}</p>`;
  return { title: `Couldn't connect ${name}`, body: text + buildActionForm(nonce, ApprovalAction.Ask, "Try again", "btn primary") };
}

function buildWaitParts(view: ViewOf<"wait">): StepParts {
  const { nonce, phones, pagePlatform, nowMs, step: { phoneId, receipt: { deadlineMs, matchNumber = null } } } = view;
  const isOnPhone = pagePlatform !== null && phones.some(({ id, platform }) => id === phoneId && platform === pagePlatform);
  const lead = isOnPhone ? "Open Receptor and tap this number." : "Tap this number in Receptor.";
  const open = isOnPhone ? `<div class="actions"><a class="btn primary" href="${OPEN_APP_ADDRESS}">Open Receptor</a></div>` : "";
  const number = `<div ${ApprovalMark.Number}${matchNumber === null ? " hidden" : ""}><p class="lead">${lead}</p><p class="match">${matchNumber ?? ""}</p>${open}</div>`;
  const seconds = toSecondsLeft(deadlineMs, nowMs);
  return {
    title: `Approve on ${getName(phones, phoneId)}`,
    body: `<div ${ApprovalMark.Step}="${nonce}"><p class="lead">${buildAppText(view)} wants to connect.</p>${number}${buildNotice(null)}
<p class="status-row"><span class="spinner"></span><span ${ApprovalMark.Seconds}="${seconds}">${toTimeLeftText(seconds)}</span></p></div>
<div class="actions" ${ApprovalMark.Manual}>${buildActionForm(nonce, ApprovalAction.Check, "Check again", "btn primary")}</div>`,
  };
}

export function toSecondsLeft(deadlineMs: number, nowMs: number): number {
  return Math.max(0, Math.ceil((deadlineMs - nowMs) / 1000));
}

function getName(phones: ApprovalPhone[], phoneId: string): string {
  const phone = phones.find(({ id }) => id === phoneId);
  if (phone === undefined) throw new Error("Approval step names a phone outside the sign-in");
  return phone.name;
}

function buildPlaces({ phones, approvedIds, step }: ApprovalView): string {
  if (phones.length < 2) return "";
  const currentId = step.kind === "finish" ? null : step.phoneId;
  const rows = phones.map(({ id, name }) => {
    const state = approvedIds.includes(id) ? "Approved" : id === currentId ? CURRENT_STATES[toCurrentState(step)] : "Later";
    return `<li class="choice"><span class="choice-body"><span class="choice-title">${escapeHtml(name)}</span><span class="choice-sub">${state}</span></span></li>`;
  });
  return `<ul class="places">${rows.join("")}</ul>`;
}

const CURRENT_STATES = { waiting: "Waiting", failed: "Not connected", next: "Next" };

function toCurrentState(step: ApprovalView["step"]): keyof typeof CURRENT_STATES {
  if (step.kind === "wait") return "waiting";
  return step.kind === "ask" && step.failure !== null ? "failed" : "next";
}

function buildExit({ nonce, isAdding, approvedIds, step }: ApprovalView): string {
  if (isAdding) return `<div class="actions">${buildActionForm(nonce, ApprovalAction.Cancel, "Cancel", "btn")}</div>`;
  if (approvedIds.length === 0 || step.kind === "finish") return "";
  return `<div class="actions">${buildActionForm(nonce, ApprovalAction.Finish, `Finish with ${approvedIds.length === 1 ? "1 phone" : `${approvedIds.length} phones`}`, "btn")}</div>`;
}

export function buildReturnPage(appName: string, callback: string, staysInBrowser: boolean, script: string | null): Response {
  const form = staysInBrowser ? toReturnForm(callback) : null;
  const way = form === null ? `<a class="btn primary" href="${escapeHtml(callback)}" ${ApprovalMark.Return}>Go back</a>` : buildReturnForm(form);
  const frame = buildFrame(script);
  return buildApprovalPage(200, APPROVED_TITLE, `<p class="lead">Going back to ${escapeHtml(appName)}.</p>
<div class="actions">${way}</div>`, script, form === null ? frame : { ...frame, policy: frame.policy.replace(OWN_FORMS, WEB_FORMS) });
}

function buildReturnForm({ action, fields }: ReturnForm): string {
  const inputs = fields.map(([name, value]) => buildHidden(name, value)).join("");
  return `<form action="${escapeHtml(action)}" ${ApprovalMark.Return}>${inputs}<button class="btn primary">Go back</button></form>`;
}

export function buildEndedPage(dashboard: string | null): Response {
  return buildMessagePage(400, "This sign-in has ended", "If your AI app isn't connected, start again there.", dashboard === null ? undefined : { href: dashboard, label: "Open dashboard" });
}

export function buildCantConnectPage(status = 400): Response {
  return buildMessagePage(status, "Can't connect", "Start again in your AI app.");
}
