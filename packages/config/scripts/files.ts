import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import type { Schema } from "./types-from-schema.ts";

export const settingsFile = fileURLToPath(new URL("../settings.json", import.meta.url));
export const typesFile = fileURLToPath(new URL("../src/settings.types.ts", import.meta.url));

export function readSchema(): Schema {
  return JSON.parse(readFileSync(new URL("../settings.schema.json", import.meta.url), "utf8"));
}
