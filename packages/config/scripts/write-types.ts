import { writeFileSync } from "node:fs";
import { readSchema, typesFile } from "./files.ts";
import { typesFromSchema } from "./types-from-schema.ts";

writeFileSync(typesFile, typesFromSchema(readSchema()));
console.log("src/settings.types.ts is up to date with settings.schema.json.");
