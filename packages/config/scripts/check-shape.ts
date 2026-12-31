import { Ajv2020, type ErrorObject } from "ajv/dist/2020.js";
import { readSchema } from "./files.ts";

// `verbose` adds the value, and the part of the schema it broke, to each error.
const ajv = new Ajv2020({ allErrors: true, allowUnionTypes: true, verbose: true });
const validate = ajv.compile(readSchema());

/** Compares the settings with settings.schema.json. Returns one plain sentence for each problem. */
export function checkShape(settings: unknown): string[] {
  return validate(settings) ? [] : (validate.errors ?? []).map((error) => explain(error, settings));
}

const kinds: Record<string, string> = {
  string: 'text in "quotes"',
  integer: "a whole number without quotes",
  boolean: "true or false, without quotes",
  null: "null",
  object: "a group in { }",
  array: "a list in [ ]",
};

function explain(error: ErrorObject, settings: unknown): string {
  const path = readablePath(error.instancePath, settings);
  const found = JSON.stringify(error.data);
  const rule = error.parentSchema ?? {};
  const params = error.params;

  switch (error.keyword) {
    case "additionalProperties": {
      const known = Object.keys(rule.properties).join(", ");
      return `${path}: "${params.additionalProperty}" is not a known name. Check the spelling. Allowed here: ${known}.`;
    }
    case "required":
      return `${path}: "${params.missingProperty}" is missing. Add it back.`;
    case "type": {
      const expected = [params.type].flat().map((type) => kinds[type] ?? type);
      const hint = [params.type].flat().includes("null")
        ? " If it is not known yet, write null and add it to the unconfirmed list."
        : "";
      return `${path}: must be ${expected.join(" or ")}, but it is ${shorten(found)}.${hint}`;
    }
    case "minimum":
      return `${path}: must be ${params.limit} or more, but it is ${found}.`;
    case "maximum":
      return `${path}: must be ${params.limit} or less, but it is ${found}.`;
    case "enum":
      return `${path}: must be one of ${params.allowedValues.map((value: unknown) => JSON.stringify(value)).join(", ")}, but it is ${found}.`;
    case "const":
      return `${path}: must stay ${JSON.stringify(params.allowedValue)}, but it is ${found}.`;
    case "pattern":
      return `${path}: ${found} is not written the right way. Example: ${JSON.stringify(rule.examples?.[0])}.`;
    case "minLength":
      return `${path}: must not be empty.`;
    case "minItems":
      return `${path}: needs at least one entry.`;
    default:
      return `${path}: ${error.message}.`;
  }
}

const shorten = (text: string) => (text.length > 40 ? `${text.slice(0, 40)}…` : text);

/** Turns "/items/4/size" into "items.bucket.size", so that nobody has to count entries. */
function readablePath(pointer: string, settings: unknown): string {
  let value = settings;
  const names = pointer
    .split("/")
    .slice(1)
    .map((key) => {
      const inList = Array.isArray(value);
      value = (value as Record<string, unknown>)[key];
      const { id } = (value ?? {}) as { id?: unknown };
      if (!inList) return key;
      return typeof id === "string" ? id : `entry ${Number(key) + 1}`;
    });
  return names.length ? names.join(".") : "The file";
}
