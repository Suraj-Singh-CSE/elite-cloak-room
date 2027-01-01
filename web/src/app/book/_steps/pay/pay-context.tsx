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
import { isApiError, networkError, type ApiError } from "@/lib/api/api-error";
import {
  getBooking,
  quoteBooking,
  startPayment,
  verifyPayment,
  type BookingStatus,
  type BookingView,
  type CheckoutResult,
  type DraftStep,
} from "@/lib/api/booking-api";
import { useBookingFlow } from "../../_flow/booking-flow-provider";
import { useBookingSetup } from "../../_flow/config-context";
import { canOpenStep } from "../../_flow/steps";
import {
  checkoutOptions,
  failureCategory,
  loadCheckout,
  type CheckoutFailure,
  type FailureCategory,
} from "./razorpay";

/*
 * The state of step 5 (C5) that its column and its card share: the price (`quoteBooking`), the
 * terms box, and the payment. How a payment goes:
 *
 *   idle ──Pay──► starting (startPayment, checkout.js) ──► checkout (Razorpay's window)
 *     checkout ──handler──► confirming: verifyPayment (for the screen only), then getBooking
 *                           every few seconds until the API says CONFIRMED ──► the confirmation
 *                           └── no answer within `paymentTiming.maxWaitMs` ──► waiting (Check again)
 *     checkout ──closed──► cancelled, or failed (payment.failed came before) ──Try again──► starting
 *   startPayment: payments-unavailable ──► unavailable (Pay stays disabled);
 *                 payment-in-progress ──► confirming; quote-expired ──► the price again
 *
 * Nothing here treats the checkout's answer or verify's "confirmed" as a confirmation: only the
 * booking as the API reads it (status CONFIRMED, set by the signed webhook) shows C6.
 */

export type PayPhase =
  | { kind: "idle" }
  | { kind: "starting" }
  | { kind: "checkout" }
  | { kind: "confirming" }
  | { kind: "waiting" }
  | { kind: "cancelled" }
  | { kind: "failed"; category: FailureCategory }
  | { kind: "unavailable" };

export type QuoteState =
  { kind: "ready" } | { kind: "quoting" } | { kind: "failed"; error: ApiError };

/** Tests make these short. The waits between reads of the booking, then the longest wait. */
export const paymentTiming = {
  pollDelaysMs: [2000, 2000, 3000, 4000, 5000, 8000],
  maxWaitMs: 120_000,
};

const paidStatuses: ReadonlySet<BookingStatus> = new Set([
  "CONFIRMED",
  "PICKED_UP",
  "IN_STORAGE",
  "OUT_FOR_DELIVERY",
  "DELIVERED",
]);

/** A payment Razorpay has taken but the webhook has not decided on yet. */
function paymentOnItsWay(booking: BookingView): boolean {
  return (
    booking.status === "AWAITING_PAYMENT" &&
    (booking.payment?.status === "AUTHORIZED" || booking.payment?.status === "CAPTURED")
  );
}

function asApiError(error: unknown): ApiError {
  return isApiError(error) ? error : networkError();
}

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

type PayValue = {
  quote: QuoteState;
  /** Prices the booking again (after it expired, or after an error). */
  requote: () => Promise<void>;
  phase: PayPhase;
  /** An error to show beside Pay, such as no network; Pay can be tried again. */
  error: ApiError | "checkout-not-loaded" | "not-payable" | null;
  termsAccepted: boolean;
  setTermsAccepted: (accepted: boolean) => void;
  /** true after Pay was pressed without the terms. */
  termsMissing: boolean;
  pay: () => Promise<void>;
  /** After "waiting": reads the booking again and waits some more. */
  checkAgain: () => void;
  dismiss: () => void;
  /** Edit of a section: moves a priced booking back to DRAFT on the server, then opens the step. */
  edit: (step: DraftStep) => Promise<void>;
  canEdit: (step: DraftStep) => boolean;
};

const PayContext = createContext<PayValue | null>(null);

export function usePay(): PayValue {
  const value = useContext(PayContext);
  if (!value) throw new Error("usePay() needs the PayProvider of step 5");
  return value;
}

export function PayProvider({ children }: { step: DraftStep; children: ReactNode }) {
  const { text } = useBookingSetup();
  const { booking, registry, refresh, update, goTo } = useBookingFlow();
  const [quote, setQuote] = useState<QuoteState>({ kind: "ready" });
  const [phase, setPhase] = useState<PayPhase>(() =>
    paymentOnItsWay(booking) ? { kind: "confirming" } : { kind: "idle" },
  );
  const [error, setError] = useState<PayValue["error"]>(null);
  const [termsAccepted, setTermsAccepted] = useState(false);
  const [termsMissing, setTermsMissing] = useState(false);
  const bookingRef = useRef(booking);
  useEffect(() => {
    bookingRef.current = booking;
  }, [booking]);
  const mounted = useRef(true);
  const busy = useRef(false);
  const polling = useRef(0);
  const quotedVersion = useRef<number | null>(null);
  const quoteConflicts = useRef(0);
  const failure = useRef<FailureCategory | null>(null);
  /** true while Edit moves the booking back to a draft: it must not be priced again on the way out. */
  const leaving = useRef(false);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      polling.current += 1;
    };
  }, []);

  // ---- The price ----

  const runQuote = useCallback(async () => {
    const current = bookingRef.current;
    setQuote({ kind: "quoting" });
    setError(null);
    try {
      await quoteBooking(current.id, current.version);
      await refresh().catch(() => undefined);
      quoteConflicts.current = 0;
      if (mounted.current) setQuote({ kind: "ready" });
    } catch (caught) {
      const apiError = asApiError(caught);
      if (apiError.reason === "booking-changed" && quoteConflicts.current < 2) {
        // Changed in another tab: load it; a draft is priced again by the effect below.
        quoteConflicts.current += 1;
        quotedVersion.current = null;
        await refresh().catch(() => undefined);
        if (mounted.current) setQuote({ kind: "ready" });
        return;
      }
      if (apiError.reason === "payment-in-progress") {
        if (mounted.current) setQuote({ kind: "ready" });
        setPhase({ kind: "confirming" });
        return;
      }
      if (mounted.current) setQuote({ kind: "failed", error: apiError });
    }
  }, [refresh]);

  // A draft that reaches step 5 is priced at once: that holds its time slots for 30 minutes.
  useEffect(() => {
    if (booking.status !== "DRAFT" || leaving.current) return;
    if (quotedVersion.current === booking.version) return;
    quotedVersion.current = booking.version;
    void runQuote();
  }, [booking.status, booking.version, runQuote]);

  const requote = useCallback(async () => {
    if (busy.current) return;
    busy.current = true;
    try {
      quotedVersion.current = bookingRef.current.version;
      await runQuote();
    } finally {
      busy.current = false;
    }
  }, [runQuote]);

  // ---- Waiting for the webhook ----

  const poll = useCallback(async () => {
    const run = ++polling.current;
    const started = Date.now();
    const delays = paymentTiming.pollDelaysMs;
    for (let attempt = 0; ; attempt += 1) {
      await sleep(delays[Math.min(attempt, delays.length - 1)] ?? 2000);
      if (run !== polling.current) return;
      let latest: BookingView | null = null;
      try {
        latest = await getBooking(bookingRef.current.id);
      } catch (caught) {
        // No network for a moment: keep waiting. A 404 ends it.
        if (isApiError(caught) && caught.status === 404) {
          setPhase({ kind: "waiting" });
          return;
        }
      }
      if (run !== polling.current) return;
      if (latest && paidStatuses.has(latest.status)) {
        // The flow shows the confirmation once it has the booking as CONFIRMED.
        await refresh().catch(() => undefined);
        return;
      }
      if (latest && latest.status !== "AWAITING_PAYMENT") {
        // Back to a draft, cancelled or expired while paying: the webhook refunds the payment.
        setPhase({ kind: "idle" });
        setError("not-payable");
        await refresh().catch(() => undefined);
        return;
      }
      if (Date.now() - started >= paymentTiming.maxWaitMs) {
        setPhase({ kind: "waiting" });
        return;
      }
    }
  }, [refresh]);

  // Every way into "confirming" (the checkout's answer, payment-in-progress, a payment already on
  // its way, Check again) reads the booking until the webhook has decided.
  useEffect(() => {
    if (phase.kind !== "confirming") return;
    const timer = setTimeout(() => void poll(), 0);
    return () => clearTimeout(timer);
  }, [phase.kind, poll]);

  const checkAgain = useCallback(() => setPhase({ kind: "confirming" }), []);

  // ---- Paying ----

  const pay = useCallback(async () => {
    if (busy.current) return;
    if (!termsAccepted) {
      setTermsMissing(true);
      document.getElementById("pay-terms")?.focus();
      return;
    }
    busy.current = true;
    setError(null);
    setPhase({ kind: "starting" });
    failure.current = null;
    try {
      const current = bookingRef.current;
      let start;
      try {
        start = await startPayment(current.id);
      } catch (caught) {
        const apiError = asApiError(caught);
        if (apiError.reason === "payments-unavailable") setPhase({ kind: "unavailable" });
        else if (apiError.reason === "payment-in-progress") setPhase({ kind: "confirming" });
        else if (apiError.reason === "quote-expired") {
          setPhase({ kind: "idle" });
          await refresh().catch(() => undefined);
          setError(apiError);
        } else if (apiError.reason === "booking-not-payable") {
          setPhase({ kind: "idle" });
          setError(apiError);
          await refresh().catch(() => undefined);
        } else {
          setPhase({ kind: "idle" });
          setError(apiError);
        }
        return;
      }

      let Checkout;
      try {
        Checkout = await loadCheckout();
      } catch {
        setPhase({ kind: "idle" });
        setError("checkout-not-loaded");
        return;
      }
      if (!mounted.current) return;

      let settled = false;
      const checkout = new Checkout(
        checkoutOptions(start, text.brand, {
          onPaid: (response: CheckoutResult) => {
            settled = true;
            setPhase({ kind: "confirming" });
            // For the screen only. Whatever it answers, the booking is read until it is CONFIRMED.
            void verifyPayment(current.id, response).catch(() => undefined);
          },
          onDismiss: () => {
            if (settled) return;
            settled = true;
            const category = failure.current;
            setPhase(category ? { kind: "failed", category } : { kind: "cancelled" });
          },
        }),
      );
      checkout.on("payment.failed", (response: CheckoutFailure) => {
        // Razorpay's window stays open and offers another try; the state shows once it is closed.
        failure.current = failureCategory(response);
      });
      setPhase({ kind: "checkout" });
      checkout.open();
    } finally {
      busy.current = false;
    }
  }, [refresh, termsAccepted, text.brand]);

  const dismiss = useCallback(() => setPhase({ kind: "idle" }), []);

  // ---- Edit ----

  const canEdit = useCallback(
    (step: DraftStep) => canOpenStep(registry, bookingRef.current, step),
    [registry],
  );

  const edit = useCallback(
    async (step: DraftStep) => {
      if (busy.current || !canEdit(step)) return;
      busy.current = true;
      leaving.current = true;
      setError(null);
      let left = false;
      try {
        if (bookingRef.current.status === "AWAITING_PAYMENT") {
          // Any change moves a priced booking back to DRAFT and releases its slots (the API).
          try {
            await update({ draftStep: step });
          } catch (caught) {
            const apiError = asApiError(caught);
            if (apiError.reason === "payment-in-progress") setPhase({ kind: "confirming" });
            else setError(apiError);
            return;
          }
        }
        left = await goTo(step);
      } finally {
        busy.current = false;
        if (!left) {
          leaving.current = false;
          // Still here, but a draft now: price it again.
          if (bookingRef.current.status === "DRAFT") {
            quotedVersion.current = bookingRef.current.version;
            void runQuote();
          }
        }
      }
    },
    [canEdit, goTo, runQuote, update],
  );

  const value = useMemo<PayValue>(
    () => ({
      quote,
      requote,
      phase,
      error,
      termsAccepted,
      setTermsAccepted: (accepted: boolean) => {
        setTermsAccepted(accepted);
        if (accepted) setTermsMissing(false);
      },
      termsMissing,
      pay,
      checkAgain,
      dismiss,
      edit,
      canEdit,
    }),
    [
      quote,
      requote,
      phase,
      error,
      termsAccepted,
      termsMissing,
      pay,
      checkAgain,
      dismiss,
      edit,
      canEdit,
    ],
  );

  return <PayContext.Provider value={value}>{children}</PayContext.Provider>;
}
