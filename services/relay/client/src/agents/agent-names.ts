import type { Agent, Overview, Phone } from "../../../src/api/owner-api.ts";
import { removeUnseen } from "../../../src/shared/client-name.ts";
import { toVisible } from "../controls/visible-text.ts";

const SHORT_ID_CHARS = 6;
export const UNNAMED_AGENT = "Unnamed agent";
const UNKNOWN_PHONE = "a phone that isn't linked any more";
const THE_APP = "the app it runs in";
const COMPUTER = "On a computer";
export const OWNER_NAME = "You";
export const RECEPTOR_NAME = "Receptor";
const LOOPBACK_HOSTS: readonly string[] = ["localhost", "127.0.0.1", "[::1]"];

function toDrawnName(name: string): string {
  return removeUnseen(name).normalize("NFKC").trim().toLowerCase();
}

export function isDrawnAlike(name: string, other: string): boolean {
  return toDrawnName(name) === toDrawnName(other);
}

export function isReservedName(name: string): boolean {
  return [OWNER_NAME, RECEPTOR_NAME].some((reserved) => isDrawnAlike(name, reserved));
}

export function toShortId(id: string): string {
  return toVisible(id.slice(0, SHORT_ID_CHARS));
}

function hasText(value: string | null): value is string {
  return value !== null && value.trim() !== "";
}

function isOnComputer({ appHost }: Pick<Agent, "appHost">): boolean {
  return hasText(appHost) && LOOPBACK_HOSTS.includes(appHost);
}

export function toAgentName({ appName, appHost }: Pick<Agent, "appName" | "appHost">): string {
  if (hasText(appName)) return toVisible(appName);
  return hasText(appHost) && !isOnComputer({ appHost }) ? toVisible(appHost) : UNNAMED_AGENT;
}

export function findAgentHost(agent: Agent): string | null {
  if (isOnComputer(agent)) return COMPUTER;
  return hasText(agent.appHost) && toVisible(agent.appHost) !== toAgentName(agent) ? toVisible(agent.appHost) : null;
}

export function hasLookalike(agent: Agent, agents: readonly Agent[]): boolean {
  return agents.some((other) => other.id !== agent.id && isDrawnAlike(toAgentName(other), toAgentName(agent)) && findAgentHost(other) === findAgentHost(agent));
}

export function toAppPlace({ appName, appHost }: Pick<Agent, "appName" | "appHost">): string {
  if (hasText(appHost) && !isOnComputer({ appHost })) return toVisible(appHost);
  return hasText(appName) ? toVisible(appName) : THE_APP;
}

export function toDistinctAgentName(agent: Agent, agents: readonly Agent[]): string {
  const name = toAgentName(agent);
  const isShared = agents.some((other) => other.id !== agent.id && isDrawnAlike(toAgentName(other), name));
  return isShared || isReservedName(name) ? `${name} (${toShortId(agent.id)})` : name;
}

export function toPhoneName({ name }: Pick<Phone, "name">): string {
  return toVisible(name);
}

export function findPhoneNameById({ phones }: Pick<Overview, "phones">, phoneId: string): string {
  const phone = phones.find(({ id }) => id === phoneId);
  return phone === undefined ? UNKNOWN_PHONE : toPhoneName(phone);
}

export function listAgentPhoneNames(agent: Agent, overview: Pick<Overview, "phones">): string[] {
  return agent.phones.map(({ phoneId }) => findPhoneNameById(overview, phoneId));
}
