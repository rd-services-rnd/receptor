import { CONNECTION_REF } from "../owner/connection-ref.ts";
import { NarrowKind } from "../owner/narrow-command.ts";
import { ID_RE, isJsonObject } from "../shared/logic.ts";
import type { Member } from "./set-members.ts";

const ENDINGS = "endings";

export type EndingKind = NarrowKind.Revoke | NarrowKind.SignOut;

export interface PhoneEnding {
  phoneId: string;
  ref: string;
  kind: EndingKind;
}

export interface OrderedEnding extends PhoneEnding {
  isQueued: boolean;
}

export function buildEndings(members: Member[], kind: EndingKind): PhoneEnding[] {
  return members.flatMap(({ phoneId, connectionRef }) => connectionRef ? [{ phoneId, ref: connectionRef, kind }] : []);
}

export class SetEndings {
  constructor(private readonly kv: SyncKvStorage) {}

  list(): PhoneEnding[] {
    const value = this.kv.get<unknown>(ENDINGS);
    if (value === undefined) return [];
    if (!Array.isArray(value) || !value.every(isPhoneEnding)) throw new Error("Unreadable connection endings");
    return value;
  }

  add(endings: PhoneEnding[]): void {
    if (endings.length > 0) this.kv.put(ENDINGS, [...this.list(), ...endings]);
  }

  delete({ phoneId, ref }: PhoneEnding): void {
    const left = this.list().filter((ending) => ending.phoneId !== phoneId || ending.ref !== ref);
    if (left.length > 0) this.kv.put(ENDINGS, left);
    else this.kv.delete(ENDINGS);
  }
}

function isPhoneEnding(value: unknown): value is PhoneEnding {
  return isJsonObject(value) && typeof value.phoneId === "string" && ID_RE.test(value.phoneId) && typeof value.ref === "string" && CONNECTION_REF.test(value.ref)
    && (value.kind === NarrowKind.Revoke || value.kind === NarrowKind.SignOut);
}
