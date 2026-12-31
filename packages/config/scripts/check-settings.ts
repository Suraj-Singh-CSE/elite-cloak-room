import type { Settings } from "../src/settings.types.ts";
import { checkRules } from "./check-rules.ts";
import { checkShape } from "./check-shape.ts";

export type CheckResult = { settings: Settings; problems: [] } | { problems: string[] };

/** Checks the text of a settings file. An empty list of problems means that it is fine. */
export function checkSettings(text: string): CheckResult {
  let settings: unknown;
  try {
    settings = JSON.parse(text);
  } catch (error) {
    const reason = error instanceof Error ? error.message : String(error);
    return {
      problems: [
        `The file cannot be read: ${reason}. Often a comma or a quote is missing, or there is a comma after the last entry.`,
      ],
    };
  }
  // The rules can only be checked when every value is there and of the right kind.
  const shapeProblems = checkShape(settings);
  if (shapeProblems.length > 0) return { problems: shapeProblems };
  const ruleProblems = checkRules(settings as Settings);
  if (ruleProblems.length > 0) return { problems: ruleProblems };
  return { settings: settings as Settings, problems: [] };
}
