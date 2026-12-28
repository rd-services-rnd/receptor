export const CONNECTION_REF = /^[a-z0-9]{1,32}$/;
const GRANT_REF = /^[0-9a-f]{32}$/;

export function isGrantRef(ref: string): boolean {
  return GRANT_REF.test(ref);
}
