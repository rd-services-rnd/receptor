import { readFileSync } from "node:fs";

export interface ProtocolCall {
  method: string;
  path: string;
}

export interface ProtocolRelay {
  gateway: {
    frameField: string;
    frames: Record<string, { from: "relay" | "phone"; fields: string[]; optionalFields?: string[]; optionalFieldValues?: Record<string, unknown> }>;
    binaryFrames: { kindBytes: number; idBytes: number; kinds: Record<string, { from: "relay" | "phone"; code: number }> };
    requestBodyMaxBytes: number;
    replyWindowBytes: number;
    bytesPerMegabyte: number;
    uploadLimitText: string;
    usageLimits: string[];
    requestHeaders: string[];
    phoneRoutes: ProtocolCall[];
  };
  control: { clerkWebhook: ProtocolCall; phoneCalls: ProtocolCall[]; deletedCloseCode: number; phoneSocketHeaders: string[] };
  updates: {
    phoneCalls: ProtocolCall[];
    feedObject: string;
    apkObject: string;
    runtimeApkObject: string;
    sandboxApkObject: string;
    sandboxApkFields: string[];
    feedFields: string[];
    noFeedError: string;
    maxBuild: number;
    maxApkBytes: number;
    maxNotes: number;
    maxNoteChars: number;
  };
  narrowing: { kinds: string[]; fields: string[]; resultField: string; results: string[] };
  pushWake: {
    phoneCalls: ProtocolCall[];
    platformHeader: string;
    platforms: string[];
    tokenFields: string[];
    activityTokenFields: string[];
    activityGraceMs: number;
    apnsEnvironments: string[];
    payloadFields: Record<string, string>;
    wakeKinds: string[];
    wakeTimeoutMs: number;
    silentGraceMs: number;
    wakeDebounceMs: number;
  };
}

export function readProtocolRelay(): ProtocolRelay {
  return JSON.parse(readFileSync(new URL("../../../../protocol/relay.json", import.meta.url), "utf8")) as ProtocolRelay;
}
