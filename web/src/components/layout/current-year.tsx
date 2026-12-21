"use client";

import { useSyncExternalStore } from "react";

const currentYear = () =>
  new Intl.DateTimeFormat("en", { year: "numeric", timeZone: "Asia/Kolkata" }).format(new Date());

const neverChanges = () => () => {};

/**
 * Pages are built once and can stay online into the next year. The page first shows the year it
 * was built in, passed by the server, and then the visitor's browser corrects it.
 */
export function CurrentYear({ builtIn }: { builtIn: string }) {
  return useSyncExternalStore(neverChanges, currentYear, () => builtIn);
}
