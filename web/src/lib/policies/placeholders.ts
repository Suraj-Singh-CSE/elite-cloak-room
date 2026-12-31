import { formatRupees } from "@elite-cloak-room/config/money";

/*
 * A policy that mentions a price writes the setting's path in double braces, such as
 * {{storage.extraWeekPaise}}, and the page shows "₹149". The price then changes with
 * packages/config and is never typed into a policy file.
 *
 * Only amounts in paise can be filled in, so a policy cannot show other settings by accident.
 */

const placeholderPattern = /\{\{\s*([^{}]*?)\s*\}\}/g;
const pathPattern = /^[a-zA-Z][a-zA-Z0-9]*(\.[a-zA-Z][a-zA-Z0-9]*)*$/;

/** Replaces every {{path}} with the price at that path of `settings`. Stops on any problem. */
export function fillPlaceholders(text: string, settings: object): string {
  return text.replace(placeholderPattern, (_match, path: string) => {
    if (!pathPattern.test(path) || !path.endsWith("Paise")) {
      throw new Error(
        `"{{${path}}}" is not a price. Only settings whose name ends in "Paise" can be used`,
      );
    }
    const value = readPath(settings, path);
    if (value === undefined) {
      throw new Error(`"{{${path}}}" is not in packages/config/settings.json`);
    }
    if (value === null) {
      throw new Error(
        `"{{${path}}}" has no value yet in packages/config/settings.json. Keep "₹[X]" in the text until it is decided`,
      );
    }
    if (typeof value !== "number") {
      throw new Error(`"{{${path}}}" is not a number in packages/config/settings.json`);
    }
    return formatRupees(value);
  });
}

function readPath(source: object, path: string): unknown {
  let current: unknown = source;
  for (const key of path.split(".")) {
    // Own properties only, so names such as "constructor" or "__proto__" find nothing.
    if (typeof current !== "object" || current === null || !Object.hasOwn(current, key)) {
      return undefined;
    }
    current = (current as Record<string, unknown>)[key];
  }
  return current;
}
