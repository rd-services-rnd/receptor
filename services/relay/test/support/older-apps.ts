import { APPROVAL_HEADER } from "../../src/approval/approval-reason.ts";
import { PLATFORM_HEADER } from "../../src/phone/phone-status.ts";
import { SET_SUPPORT, SET_VERSION } from "../../src/sets/set-phone.ts";

export interface OlderApp {
  name: string;
  hasPushToken: boolean;
  headers: Record<string, string>;
}

const SETS = { [SET_SUPPORT]: SET_VERSION, [APPROVAL_HEADER]: SET_VERSION };

const olderIphone = (build: number): OlderApp => ({
  name: "iPhone build " + build,
  hasPushToken: true,
  headers: { ...SETS, [PLATFORM_HEADER]: "ios", "receptor-app-version": "0.1.0" },
});

const olderAndroid = (version: string): OlderApp => ({
  name: "Android " + version,
  hasPushToken: false,
  headers: { ...SETS, "receptor-app-version": version },
});

export const OLDER_IPHONES = [11, 12, 13, 14].map(olderIphone);
export const OLDER_ANDROIDS = ["0.3.100012", "0.3.100030"].map(olderAndroid);
