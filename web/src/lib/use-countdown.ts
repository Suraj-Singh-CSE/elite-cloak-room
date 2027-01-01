"use client";

import { useCallback, useSyncExternalStore } from "react";

/** Whole seconds from now until `deadline` (a time in ms, as from Date.now()), never below 0. */
export function secondsUntil(deadline: number | undefined, now = Date.now()): number {
  return deadline === undefined ? 0 : Math.max(0, Math.ceil((deadline - now) / 1000));
}

/** "0:30", "1:05", "12:00": minutes and seconds of a wait. */
export function formatCountdown(seconds: number): string {
  const s = Math.max(0, Math.ceil(seconds));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
}

/**
 * The seconds left until `deadline`, updated every second while it runs. The timer stops at 0 and
 * when the component goes away. Keep the deadline (not the seconds) in state, so a countdown
 * survives moving between steps.
 */
export function useCountdown(deadline: number | undefined): number {
  const subscribe = useCallback(
    (onChange: () => void) => {
      if (deadline === undefined || deadline <= Date.now()) return () => {};
      const timer = setInterval(() => {
        onChange();
        if (Date.now() >= deadline) clearInterval(timer);
      }, 1000);
      return () => clearInterval(timer);
    },
    [deadline],
  );
  // Whole seconds, so the value stays the same between React's reads within a second.
  return useSyncExternalStore(
    subscribe,
    () => secondsUntil(deadline),
    () => 0,
  );
}
