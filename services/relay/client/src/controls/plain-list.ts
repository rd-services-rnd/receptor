const COUNT = new Intl.NumberFormat("en-GB");

export function toCountText(count: number): string {
  return COUNT.format(count);
}

export function toCounted(count: number, one: string, many = `${one}s`): string {
  return `${toCountText(count)} ${count === 1 ? one : many}`;
}

export function toListText(names: readonly string[], joiner: "and" | "or"): string {
  if (names.length <= 1) return names[0] ?? "";
  return `${names.slice(0, -1).join(", ")} ${joiner} ${names[names.length - 1]}`;
}
