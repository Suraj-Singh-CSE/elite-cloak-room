import type { Settings } from "./settings.types";

type PathsOf<T> = {
  [K in keyof T & string]: T[K] extends readonly unknown[]
    ? K
    : T[K] extends object
      ? K | `${K}.${PathsOf<T[K]>}`
      : K;
}[keyof T & string];

/** The dotted path of a value, such as "contact.phone". A misspelled path is a type error. */
export type SettingsPath = PathsOf<Settings>;
