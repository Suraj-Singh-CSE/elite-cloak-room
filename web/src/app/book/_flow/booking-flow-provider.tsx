"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { useRouter } from "next/navigation";
import { ApiError, isApiError, networkError } from "@/lib/api/api-error";
import {
  getBooking,
  isUuid,
  updateBooking,
  type BookingPatch,
  type BookingView,
  type DraftStep,
} from "@/lib/api/booking-api";
import { BookingLoadError, BookingSkeleton } from "./states";
import {
  bookingPath,
  canOpenStep,
  definitionOf,
  isEditable,
  nextOpenStep,
  type StepRegistry,
} from "./steps";

/**
 * Choices a step has made but not saved yet, such as add-ons while their change waits to be sent.
 * The summary card shows its estimate with them, so the total follows every click at once.
 */
export type BookingPreview = Partial<Pick<BookingView, "addOns" | "packing" | "extraWeeks">>;

/** Saves a step's unsaved choices before the flow leaves it. false: it failed, stay. */
export type FlushHandler = () => Promise<boolean>;

export type BookingFlowValue = {
  /** The booking as the API last answered it. Never changed in the browser. */
  booking: BookingView;
  registry: StepRegistry;
  /** true while a change is being sent. */
  saving: boolean;
  /** "booking-changed": a change was refused because the booking changed elsewhere; it was reloaded. */
  notice: "booking-changed" | null;
  dismissNotice: () => void;
  /**
   * Sends a change with the booking's current version (changes wait for each other, so each one
   * uses the newest version). Resolves with the new booking, or with null when the API answered
   * `booking-changed`: then the booking is loaded again and `notice` is set. Other errors are thrown
   * (ApiError), for the step to show.
   */
  update: (patch: BookingPatch) => Promise<BookingView | null>;
  /** Saves every step's unsaved choices, saves `draftStep` and opens the step. false if it can't. */
  goTo: (step: DraftStep) => Promise<boolean>;
  /** Continue of `step`: saves, checks the step's `canContinue`, then opens the next step. */
  continueFrom: (step: DraftStep) => Promise<boolean>;
  /** Loads the booking again. */
  refresh: () => Promise<void>;
  /** A step registers what saves its unsaved choices; returns the unregister function. */
  registerFlush: (flush: FlushHandler) => () => void;
  preview: BookingPreview | null;
  setPreview: (preview: BookingPreview | null) => void;
};

const BookingFlowContext = createContext<BookingFlowValue | null>(null);

export function useBookingFlow(): BookingFlowValue {
  const value = useContext(BookingFlowContext);
  if (!value) throw new Error("useBookingFlow() needs a BookingFlowProvider");
  return value;
}

type LoadState =
  | { kind: "loading" }
  | { kind: "ready"; booking: BookingView }
  | { kind: "failed"; error: ApiError };

/**
 * Loads the booking of the address (/book/<id>/…) and keeps the API's answer. Until it has one, it
 * shows the loading skeleton or the error (C9) instead of the step. The id is the only thing the
 * address holds; the API checks that the booking is the student's (404 otherwise).
 */
export function BookingFlowProvider({
  bookingId,
  registry,
  children,
}: {
  bookingId: string;
  registry: StepRegistry;
  children: ReactNode;
}) {
  const router = useRouter();
  const [state, setState] = useState<LoadState>(() =>
    isUuid(bookingId) ? { kind: "loading" } : { kind: "failed", error: notFound() },
  );
  const [pending, setPending] = useState(0);
  const [notice, setNotice] = useState<"booking-changed" | null>(null);
  const [preview, setPreview] = useState<BookingPreview | null>(null);
  const bookingRef = useRef<BookingView | null>(null);
  const queue = useRef<Promise<unknown>>(Promise.resolve());
  const flushes = useRef(new Set<FlushHandler>());

  const commit = useCallback((booking: BookingView) => {
    const current = bookingRef.current;
    // An older answer never replaces a newer one.
    if (current && current.id === booking.id && booking.version < current.version) return;
    bookingRef.current = booking;
    setState({ kind: "ready", booking });
  }, []);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      try {
        commit(await getBooking(bookingId, signal));
      } catch (error) {
        if (signal?.aborted) return;
        const apiError = isApiError(error) ? error : networkError();
        // Keep a booking already shown; only a first load shows the error instead.
        if (bookingRef.current) throw apiError;
        setState({ kind: "failed", error: apiError });
      }
    },
    [bookingId, commit],
  );

  useEffect(() => {
    if (!isUuid(bookingId)) return;
    const controller = new AbortController();
    getBooking(bookingId, controller.signal).then(commit, (error: unknown) => {
      if (controller.signal.aborted) return;
      setState({ kind: "failed", error: isApiError(error) ? error : networkError() });
    });
    return () => controller.abort();
  }, [bookingId, commit]);

  const refresh = useCallback(() => load(), [load]);

  const update = useCallback(
    (patch: BookingPatch): Promise<BookingView | null> => {
      const run = async () => {
        const current = bookingRef.current;
        if (!current) throw new Error("The booking is not loaded yet");
        setPending((count) => count + 1);
        try {
          const next = await updateBooking(current.id, current.version, patch);
          commit(next);
          return next;
        } catch (error) {
          if (isApiError(error) && error.reason === "booking-changed") {
            await load().catch(() => undefined);
            setNotice("booking-changed");
            return null;
          }
          throw error;
        } finally {
          setPending((count) => count - 1);
        }
      };
      const result = queue.current.then(run, run);
      queue.current = result.catch(() => undefined);
      return result;
    },
    [commit, load],
  );

  const flushAll = useCallback(async () => {
    for (const flush of [...flushes.current]) {
      if (!(await flush())) return false;
    }
    return true;
  }, []);

  const open = useCallback(
    async (step: DraftStep) => {
      const booking = bookingRef.current;
      if (!booking || !canOpenStep(registry, booking, step)) return false;
      if (isEditable(booking) && booking.draftStep !== step) {
        // Only where to resume: a failure here does not keep the student from going on.
        await update({ draftStep: step }).catch(() => undefined);
      }
      router.push(bookingPath(booking.id, step));
      return true;
    },
    [registry, router, update],
  );

  const goTo = useCallback(
    async (step: DraftStep) => (await flushAll()) && open(step),
    [flushAll, open],
  );

  const continueFrom = useCallback(
    async (step: DraftStep) => {
      if (!(await flushAll())) return false;
      const booking = bookingRef.current;
      if (!booking) return false;
      const { canContinue } = definitionOf(registry, step);
      if (canContinue && !canContinue(booking)) return false;
      const next = nextOpenStep(registry, booking, step);
      return next !== null && open(next);
    },
    [flushAll, open, registry],
  );

  const registerFlush = useCallback((flush: FlushHandler) => {
    flushes.current.add(flush);
    return () => {
      flushes.current.delete(flush);
    };
  }, []);

  const dismissNotice = useCallback(() => setNotice(null), []);

  const booking = state.kind === "ready" ? state.booking : null;
  const value = useMemo<BookingFlowValue | null>(
    () =>
      booking && {
        booking,
        registry,
        saving: pending > 0,
        notice,
        dismissNotice,
        update,
        goTo,
        continueFrom,
        refresh,
        registerFlush,
        preview,
        setPreview,
      },
    [
      booking,
      registry,
      pending,
      notice,
      dismissNotice,
      update,
      goTo,
      continueFrom,
      refresh,
      registerFlush,
      preview,
    ],
  );

  if (state.kind === "loading") return <BookingSkeleton />;
  if (state.kind === "failed") {
    return (
      <BookingLoadError
        error={state.error}
        onRetry={() => {
          setState({ kind: "loading" });
          void load();
        }}
      />
    );
  }
  return <BookingFlowContext.Provider value={value}>{children}</BookingFlowContext.Provider>;
}

function notFound(): ApiError {
  // The same as the API's answer for a booking that does not exist or is someone else's.
  return new ApiError({ status: 404, detail: "Not found." });
}
