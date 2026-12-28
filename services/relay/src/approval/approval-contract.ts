export interface ApprovalCheckRequest {
  step: string;
}

export type ApprovalCheckReply =
  | { kind: "waiting"; matchNumber: string | null; notice: string | null; secondsLeft: number }
  | { kind: "moved"; location: string }
  | { kind: "approved"; callback: string };

export function toTimeLeftText(secondsLeft: number): string {
  const minutes = Math.floor(secondsLeft / 60);
  return minutes === 0 ? `Expires in ${secondsLeft} s` : `Expires in ${minutes} min ${secondsLeft % 60} s`;
}

export enum ApprovalAction {
  Choose = "choose",
  Ask = "ask",
  Check = "check",
  Finish = "finish",
  Cancel = "cancel",
}

export enum ApprovalField {
  Step = "step",
  Action = "action",
  Phone = "phone",
}

export enum ApprovalMark {
  Step = "data-step",
  Seconds = "data-seconds",
  Number = "data-number",
  Notice = "data-notice",
  Manual = "data-manual",
  Choice = "data-choice",
  Return = "data-return",
  Approved = "data-approved",
}
