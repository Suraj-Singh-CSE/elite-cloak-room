import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { formatCountdown, secondsUntil, useCountdown } from "./use-countdown";

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

test.each([
  [0, "0:00"],
  [5, "0:05"],
  [30, "0:30"],
  [65, "1:05"],
  [720, "12:00"],
])("%i seconds read %s", (seconds, text) => {
  expect(formatCountdown(seconds)).toBe(text);
});

test("seconds are rounded up and never below 0", () => {
  expect(secondsUntil(10_500, 10_000)).toBe(1);
  expect(secondsUntil(9_000, 10_000)).toBe(0);
  expect(secondsUntil(undefined, 10_000)).toBe(0);
});

test("counts down every second and stops at 0", () => {
  const deadline = Date.now() + 3000;
  const { result } = renderHook(() => useCountdown(deadline));
  expect(result.current).toBe(3);
  act(() => vi.advanceTimersByTime(1000));
  expect(result.current).toBe(2);
  act(() => vi.advanceTimersByTime(2000));
  expect(result.current).toBe(0);
  expect(vi.getTimerCount()).toBe(0);
});
