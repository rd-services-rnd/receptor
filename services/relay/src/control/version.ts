export type RelayVersion =
  | { source: "ci"; commit: string; bundleSha256: string; deployedAt: string; runUrl: string }
  | { source: "unrecorded" };

export interface VersionEnv {
  COMMIT?: string;
  BUNDLE_SHA256?: string;
  DEPLOYED_AT?: string;
  RUN_URL?: string;
}

const COMMIT_RE = /^[0-9a-f]{40}$/;
const SHA256_RE = /^[0-9a-f]{64}$/;
const UTC_TIME_RE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/;
const RUN_URL_RE = /^https:\/\/github\.com\/[\w.-]+\/[\w.-]+\/actions\/runs\/\d+(\/attempts\/\d+)?$/;

export function parseRelayVersion(env: VersionEnv): RelayVersion {
  const { COMMIT: commit, BUNDLE_SHA256: bundleSha256, DEPLOYED_AT: deployedAt, RUN_URL: runUrl } = env;
  if (!commit || !COMMIT_RE.test(commit)) return { source: "unrecorded" };
  if (!bundleSha256 || !SHA256_RE.test(bundleSha256)) return { source: "unrecorded" };
  if (!deployedAt || !UTC_TIME_RE.test(deployedAt)) return { source: "unrecorded" };
  if (!runUrl || !RUN_URL_RE.test(runUrl)) return { source: "unrecorded" };
  return { source: "ci", commit, bundleSha256, deployedAt, runUrl };
}
