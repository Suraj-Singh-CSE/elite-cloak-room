export type Entry = { path: string; name: string; value: unknown };

/**
 * Every value in the settings with its dotted path, groups included. An entry of a list is named by
 * its id, or by its position if it has none.
 */
export function walk(value: unknown, parentPath = ""): Entry[] {
  if (typeof value !== "object" || value === null) return [];
  return Object.entries(value).flatMap(([key, child]: [string, unknown]) => {
    const name = Array.isArray(value) ? (idOf(child) ?? key) : key;
    const path = parentPath ? `${parentPath}.${name}` : name;
    return [{ path, name, value: child }, ...walk(child, path)];
  });
}

function idOf(value: unknown): string | undefined {
  if (typeof value !== "object" || value === null || !("id" in value)) return undefined;
  return typeof value.id === "string" ? value.id : undefined;
}

/** All amounts of money that are filled in. */
export function amounts(settings: unknown): { path: string; paise: number }[] {
  return walk(settings).flatMap(({ path, name, value }) =>
    name.endsWith("Paise") && typeof value === "number" ? [{ path, paise: value }] : [],
  );
}
