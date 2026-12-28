import { after, before } from "node:test";

export class PhoneSocket<Frame = string | ArrayBuffer> {
  sent: Frame[] = [];
  closed: [number, string][] = [];
  tags?: string[];
  attachment: unknown = null;
  send(frame: Frame) { this.sent.push(frame); }
  close(code: number, reason: string) { this.closed.push([code, reason]); }
}

class UpgradeResponse {
  readonly headers: Headers;
  constructor(readonly body: unknown, readonly init: ResponseInit) {
    this.headers = new Headers(init.headers);
  }
  get status() { return this.init.status; }
  async text() { return String(this.body); }
}

export function enablePhoneUpgrades() {
  const globals = globalThis as unknown as Record<string, unknown>;
  const { WebSocketPair, Response } = globals;
  before(() => {
    globals.WebSocketPair = class { 0 = new PhoneSocket(); 1 = new PhoneSocket(); };
    globals.Response = UpgradeResponse;
  });
  after(() => {
    globals.Response = Response;
    if (WebSocketPair === undefined) delete globals.WebSocketPair;
    else globals.WebSocketPair = WebSocketPair;
  });
}
