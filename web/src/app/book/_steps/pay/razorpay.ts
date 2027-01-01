import { razorpay } from "@/lib/content-security-policy";
import type { CheckoutResult, PaymentStart } from "@/lib/api/booking-api";

/*
 * Razorpay's Standard Checkout in the browser (part 3.7). The script is loaded only on step 5, when
 * the student presses Pay, never on another page. What the checkout answers is passed to
 * `verifyPayment` for the screen only: only the signed webhook confirms a booking (docs/payments.md).
 */

export const checkoutScriptUrl = `${razorpay.script}/v1/checkout.js`;

/** The options this site passes, as Razorpay documents them. No secret: the key id is public. */
export type CheckoutOptions = {
  key: string;
  order_id: string;
  amount: number;
  currency: string;
  name: string;
  description: string;
  prefill: { name: string };
  theme: { color: string };
  handler: (response: CheckoutResult) => void;
  modal: { ondismiss: () => void };
};

/** `response.error` of the `payment.failed` event. Only `reason`, `source` and `step` are read. */
export type CheckoutFailure = {
  error?: { code?: string; description?: string; source?: string; step?: string; reason?: string };
};

export type CheckoutInstance = {
  open: () => void;
  on: (event: "payment.failed", listener: (response: CheckoutFailure) => void) => void;
};

export type CheckoutConstructor = new (options: CheckoutOptions) => CheckoutInstance;

declare global {
  interface Window {
    Razorpay?: CheckoutConstructor;
  }
}

/** The navy of the design, for the checkout's buttons. */
export const checkoutThemeColor = "#2c2d5b";

/** The checkout's options from the API's answer: the amount and the order are the server's. */
export function checkoutOptions(
  start: PaymentStart,
  brand: string,
  handlers: { onPaid: (response: CheckoutResult) => void; onDismiss: () => void },
): CheckoutOptions {
  return {
    key: start.keyId,
    order_id: start.orderId,
    amount: start.amountPaise,
    currency: start.currency,
    name: brand,
    description: `Booking ${start.bookingReference}`,
    prefill: { name: start.prefill.name },
    theme: { color: checkoutThemeColor },
    handler: handlers.onPaid,
    modal: { ondismiss: handlers.onDismiss },
  };
}

/**
 * The page's nonce, from one of the scripts Next.js wrote. Browsers hide the attribute's value once
 * the page has loaded, but keep it in the `nonce` property.
 */
export function pageNonce(): string | undefined {
  for (const script of document.querySelectorAll<HTMLScriptElement>("script[nonce]")) {
    const nonce = script.nonce || script.getAttribute("nonce");
    if (nonce) return nonce;
  }
  return undefined;
}

const loadTimeoutMs = 20_000;
let loading: Promise<CheckoutConstructor> | null = null;

/**
 * Adds checkout.js once, with the page's nonce, and resolves with `window.Razorpay`. A failure is
 * not kept, so "Try again" loads it again.
 */
export function loadCheckout(): Promise<CheckoutConstructor> {
  if (window.Razorpay) return Promise.resolve(window.Razorpay);
  if (loading) return loading;

  loading = new Promise<CheckoutConstructor>((resolve, reject) => {
    const script = document.createElement("script");
    const fail = () => {
      clearTimeout(timer);
      script.remove();
      loading = null;
      reject(new Error("The payment window could not be loaded"));
    };
    const timer = setTimeout(fail, loadTimeoutMs);
    script.src = checkoutScriptUrl;
    script.async = true;
    const nonce = pageNonce();
    if (nonce) script.nonce = nonce;
    script.addEventListener("load", () => {
      clearTimeout(timer);
      if (window.Razorpay) resolve(window.Razorpay);
      else fail();
    });
    script.addEventListener("error", fail);
    document.head.append(script);
  });
  return loading;
}

/** For tests: forget a script that is loading. */
export function resetCheckoutForTests() {
  loading = null;
}

export type FailureCategory = "declined" | "authentication" | "network" | "other";

/**
 * A category for `payment.failed`, from Razorpay's codes only. Razorpay's own text (`description`)
 * is never shown: it is not ours and may change.
 */
export function failureCategory(failure: CheckoutFailure | undefined): FailureCategory {
  const { reason = "", source = "", step = "" } = failure?.error ?? {};
  if (/authentication|otp|3ds/i.test(reason) || /authentication/i.test(step))
    return "authentication";
  if (/timeout|timed_out|network|connection/i.test(reason)) return "network";
  if (/declin|insufficient|limit|blocked|invalid_card|card_|expired/i.test(reason))
    return "declined";
  if (/bank|issuer/i.test(source)) return "declined";
  return "other";
}
