/**
 * Writes the TypeScript types of settings.json from settings.schema.json, so that the two cannot
 * disagree. It knows only the parts of JSON Schema that our schema uses and stops at anything else.
 */

export type Schema = {
  $ref?: string;
  $defs?: Record<string, Schema>;
  title?: string;
  description?: string;
  type?: string | string[];
  const?: unknown;
  enum?: unknown[];
  items?: Schema;
  properties?: Record<string, Schema>;
  required?: string[];
  additionalProperties?: boolean;
  examples?: unknown[];
};

const simpleTypes: Record<string, string> = {
  string: "string",
  integer: "number",
  boolean: "boolean",
  null: "null",
};

export function typesFromSchema(root: Schema): string {
  function typeOf(schema: Schema, indent: string, where: string): string {
    if (schema.$ref) {
      const definition = root.$defs?.[schema.$ref.replace("#/$defs/", "")];
      if (!definition) throw new Error(`${where}: ${schema.$ref} does not exist`);
      return typeOf(definition, indent, where);
    }
    if (schema.const !== undefined) return JSON.stringify(schema.const);
    if (schema.enum) return schema.enum.map((value) => JSON.stringify(value)).join(" | ");
    if (schema.type === "array" && schema.items) {
      return `Array<${typeOf(schema.items, indent, `${where}[]`)}>`;
    }
    if (schema.type === "object" && schema.properties) {
      return objectType(schema, schema.properties, indent, where);
    }
    const types = [schema.type ?? []].flat().map((type) => simpleTypes[type]);
    if (types.length === 0 || types.includes(undefined)) {
      throw new Error(`${where}: this kind of schema is not supported`);
    }
    return types.join(" | ");
  }

  function objectType(
    schema: Schema,
    properties: Record<string, Schema>,
    indent: string,
    where: string,
  ): string {
    const names = Object.keys(properties);
    if (schema.additionalProperties !== false) {
      throw new Error(`${where}: needs "additionalProperties": false`);
    }
    if ([...names].sort().join() !== [...(schema.required ?? [])].sort().join()) {
      throw new Error(`${where}: every property must be in "required"`);
    }
    const inner = `${indent}  `;
    const lines = Object.entries(properties).flatMap(([name, property]) => {
      if (!property.description) throw new Error(`${where}.${name}: needs a description`);
      const key = /^\w+$/.test(name) ? name : JSON.stringify(name);
      return [
        `${inner}/** ${property.description} */`,
        `${inner}${key}: ${typeOf(property, inner, `${where}.${name}`)};`,
      ];
    });
    return ["{", ...lines, `${indent}}`].join("\n");
  }

  return [
    "// Written by `npm run types:config` from settings.schema.json. Do not edit by hand.",
    "",
    `/** ${root.description} */`,
    `export type Settings = ${typeOf(root, "", "settings")};`,
    "",
  ].join("\n");
}
