import { PagePath, PhoneTab } from "../../../src/api/owner-api.ts";

export type PageRoute =
  | { kind: "phones" }
  | { kind: "agents"; agentId: string | null }
  | { kind: "phone"; phoneId: string; tab: PhoneTab }
  | { kind: "link-phone" }
  | { kind: "plan" }
  | { kind: "settings" }
  | { kind: "missing" };

const MISSING: PageRoute = { kind: "missing" };
const ROUTE_BY_PATH: Record<string, PageRoute | undefined> = {
  [PagePath.Phones]: { kind: "phones" },
  [PagePath.Agents]: { kind: "agents", agentId: null },
  [PagePath.LinkPhone]: { kind: "link-phone" },
  [PagePath.Plan]: { kind: "plan" },
  [PagePath.Settings]: { kind: "settings" },
};

function parseTab(segment: string | undefined): PhoneTab | null {
  if (segment === undefined) return PhoneTab.Agents;
  return Object.values(PhoneTab).find((tab) => tab === segment) ?? null;
}

export function parsePageRoute(pathname: string): PageRoute {
  const path = pathname.replace(/(?<=[^/])\/$/, "");
  if (Object.hasOwn(ROUTE_BY_PATH, path)) return ROUTE_BY_PATH[path] ?? MISSING;
  const [, section, id, tabSegment, ...rest] = path.split("/");
  if (!id || rest.length > 0) return MISSING;
  if (`/${section}` === PagePath.Agents && tabSegment === undefined) return { kind: "agents", agentId: id };
  const tab = parseTab(tabSegment);
  return `/${section}` === PagePath.Phone && tab !== null ? { kind: "phone", phoneId: id, tab } : MISSING;
}
