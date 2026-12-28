const SEGMENT = /^[A-Za-z0-9_-]{1,64}$/;

function isOpenSegment(part: string): boolean {
  return part.startsWith("{") && part.endsWith("}");
}

export function matchesRoutePath(pattern: string, pathname: string): boolean {
  if (!pattern.includes("{")) return pattern === pathname;
  const parts = pattern.split("/");
  const asked = pathname.split("/");
  return parts.length === asked.length && parts.every((part, index) => isOpenSegment(part) ? SEGMENT.test(asked[index]) : part === asked[index]);
}
