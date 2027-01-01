"use client";

import { useCallback, useEffect, useState } from "react";
import { isApiError, networkError, type ApiError } from "@/lib/api/api-error";
import { getAvailability, type Availability, type IsoDate } from "@/lib/api/booking-api";
import { monthRange, type IsoMonth } from "../../_flow/dates";

export type MonthAvailability =
  | { status: "loading"; data: null }
  | { status: "ready"; data: Availability }
  | { status: "failed"; data: null; error: ApiError };

type Answers = {
  /** Answers by `kind|pickupDate|month`, forgotten by `reload()`. */
  months: ReadonlyMap<string, Availability>;
  errors: ReadonlyMap<string, ApiError>;
  /** The newest answer of any month: its `today` and window stay known while a month loads. */
  latest: Availability | null;
};

const empty: Answers = { months: new Map(), errors: new Map(), latest: null };

/**
 * The dates and slots of one month of a calendar, from `GET /api/v1/availability`: one call per
 * month (at most 31 days; the API allows 62). Months already loaded are kept, so paging back and
 * forth asks again only after `reload()` (after a `slot-*` error, when places have changed).
 *
 * `kind` PICKUP, or RETURN with the pick-up date (null: nothing is asked).
 */
export function useAvailability(
  kind: "PICKUP" | "RETURN",
  pickupDate: IsoDate | null,
  month: IsoMonth,
) {
  const enabled = kind === "PICKUP" || pickupDate !== null;
  const id = `${kind}|${pickupDate ?? ""}|${month}`;
  const [answers, setAnswers] = useState<Answers>(empty);
  const [generation, setGeneration] = useState(0);
  const known = answers.months.has(id) || answers.errors.has(id);

  useEffect(() => {
    if (!enabled || known) return;
    const controller = new AbortController();
    const { from, to } = monthRange(month);
    const query =
      kind === "RETURN" && pickupDate !== null
        ? ({ kind: "RETURN", from, to, pickupDate } as const)
        : ({ kind: "PICKUP", from, to } as const);
    getAvailability(query, controller.signal).then(
      (data) => {
        if (controller.signal.aborted) return;
        setAnswers((previous) => {
          const errors = new Map(previous.errors);
          errors.delete(id);
          return { months: new Map(previous.months).set(id, data), errors, latest: data };
        });
      },
      (error: unknown) => {
        if (controller.signal.aborted) return;
        setAnswers((previous) => ({
          ...previous,
          errors: new Map(previous.errors).set(id, isApiError(error) ? error : networkError()),
        }));
      },
    );
    return () => controller.abort();
  }, [enabled, generation, id, kind, known, month, pickupDate]);

  /** Forgets every month and loads the visible one again (also after a failed load). */
  const reload = useCallback(() => {
    setAnswers((previous) => ({ ...empty, latest: previous.latest }));
    setGeneration((value) => value + 1);
  }, []);

  const data = answers.months.get(id);
  const error = answers.errors.get(id);
  const value: MonthAvailability = data
    ? { status: "ready", data }
    : error
      ? { status: "failed", data: null, error }
      : { status: "loading", data: null };
  return { ...value, latest: answers.latest, reload };
}
