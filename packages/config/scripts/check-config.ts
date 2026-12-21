/** Run with `npm run check:config`. To check a copy, add the path of the file. */

import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { formatRupees } from "../src/money.ts";
import { checkSettings } from "./check-settings.ts";
import { settingsFile } from "./files.ts";
import { amounts } from "./walk.ts";

const [copy] = process.argv.slice(2);
// npm changes the folder before it runs a script. INIT_CWD is the folder the command was typed in.
const file = copy ? resolve(process.env.INIT_CWD ?? ".", copy) : settingsFile;

const result = checkSettings(readFileSync(file, "utf8"));

if ("settings" in result) {
  const { settings } = result;
  console.log("Amounts in rupees, to check by eye:");
  for (const { path, paise } of amounts(settings)) {
    console.log(`  ${path}: ${formatRupees(paise)}`);
  }
  console.log(`\nSwitched on: ${enabledFeatures(settings.features) || "no features"}`);
  console.log(`Waiting for the client: ${settings.unconfirmed.length} (see "unconfirmed")`);
  console.log(`\nOK: ${file} has no mistakes.`);
} else {
  const { problems } = result;
  console.error(`${problems.length} to fix in ${file}:\n`);
  for (const problem of problems) console.error(`  - ${problem}`);
  process.exitCode = 1;
}

function enabledFeatures(features: Record<string, boolean>): string {
  return Object.keys(features)
    .filter((name) => features[name])
    .join(", ");
}
