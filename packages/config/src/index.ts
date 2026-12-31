import data from "../settings.json";
import type { SettingsPath } from "./paths";
import type { Settings } from "./settings.types";

export { formatRupees } from "./money";
export type { Settings, SettingsPath };

// TypeScript cannot see from a JSON file that a value may also be null, or that a status is one of
// a few words. The types say so, and the checker proves that the file fits them.
export const settings = data as Settings;

/** False while the value, or a group that contains it, is in the "unconfirmed" list. */
export function isConfirmed(path: SettingsPath): boolean {
  return !settings.unconfirmed.some(
    (entry) => path === entry.path || path.startsWith(`${entry.path}.`),
  );
}
