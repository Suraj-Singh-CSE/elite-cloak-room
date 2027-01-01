import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  checkoutOptions,
  checkoutScriptUrl,
  failureCategory,
  loadCheckout,
  pageNonce,
  resetCheckoutForTests,
  type CheckoutConstructor,
} from "./razorpay";

const FakeCheckout = vi.fn() as unknown as CheckoutConstructor;

function checkoutScripts() {
  return [...document.querySelectorAll<HTMLScriptElement>("script")].filter(
    (script) => script.src === checkoutScriptUrl,
  );
}

beforeEach(() => {
  resetCheckoutForTests();
  delete window.Razorpay;
  document.head.innerHTML = "";
  // A script as Next.js writes it, with the page's nonce.
  const next = document.createElement("script");
  next.setAttribute("nonce", "page-nonce-1");
  document.head.append(next);
});

afterEach(() => {
  delete window.Razorpay;
  vi.useRealTimers();
});

test("the script comes from Razorpay's documented address only", () => {
  expect(checkoutScriptUrl).toBe("https://checkout.razorpay.com/v1/checkout.js");
});

test("checkout.js is added once, with the page's nonce, and gives window.Razorpay", async () => {
  expect(pageNonce()).toBe("page-nonce-1");
  const first = loadCheckout();
  const second = loadCheckout();
  const scripts = checkoutScripts();
  expect(scripts).toHaveLength(1);
  const [script] = scripts;
  expect(script!.nonce || script!.getAttribute("nonce")).toBe("page-nonce-1");
  expect(script!.async).toBe(true);
  // No inline code and no handler attributes: only src.
  expect(script!.textContent).toBe("");
  expect(script!.getAttributeNames().filter((name) => name.startsWith("on"))).toEqual([]);

  window.Razorpay = FakeCheckout;
  script!.dispatchEvent(new Event("load"));
  await expect(first).resolves.toBe(FakeCheckout);
  await expect(second).resolves.toBe(FakeCheckout);
  // Loaded: no second script.
  await expect(loadCheckout()).resolves.toBe(FakeCheckout);
  expect(checkoutScripts()).toHaveLength(1);
});

test("a script that fails is removed, and the next try loads it again", async () => {
  const first = loadCheckout();
  checkoutScripts()[0]!.dispatchEvent(new Event("error"));
  await expect(first).rejects.toThrow();
  expect(checkoutScripts()).toHaveLength(0);

  const second = loadCheckout();
  expect(checkoutScripts()).toHaveLength(1);
  window.Razorpay = FakeCheckout;
  checkoutScripts()[0]!.dispatchEvent(new Event("load"));
  await expect(second).resolves.toBe(FakeCheckout);
});

test("a script that loads without window.Razorpay counts as failed", async () => {
  const loading = loadCheckout();
  checkoutScripts()[0]!.dispatchEvent(new Event("load"));
  await expect(loading).rejects.toThrow();
});

test("the options come from the API's answer only", () => {
  const onPaid = vi.fn();
  const onDismiss = vi.fn();
  const options = checkoutOptions(
    {
      keyId: "rzp_test_K",
      orderId: "order_1",
      amountPaise: 85800,
      currency: "INR",
      bookingReference: "ECR-ABCDEFGH",
      prefill: { name: "Rahul Sharma" },
    },
    "Elite Cloak Room",
    { onPaid, onDismiss },
  );
  expect(options).toEqual({
    key: "rzp_test_K",
    order_id: "order_1",
    amount: 85800,
    currency: "INR",
    name: "Elite Cloak Room",
    description: "Booking ECR-ABCDEFGH",
    prefill: { name: "Rahul Sharma" },
    theme: { color: "#2c2d5b" },
    handler: onPaid,
    modal: { ondismiss: onDismiss },
  });
});

test.each([
  [{ reason: "payment_declined", source: "bank" }, "declined"],
  [{ reason: "insufficient_funds", source: "customer" }, "declined"],
  [{ reason: "authentication_failed", step: "payment_authentication" }, "authentication"],
  [{ reason: "payment_timed_out" }, "network"],
  [{ reason: "something_new", source: "issuer" }, "declined"],
  [{ reason: "something_new", source: "internal" }, "other"],
  [undefined, "other"],
] as const)("payment.failed %o is shown as %s", (error, category) => {
  expect(failureCategory(error ? { error } : undefined)).toBe(category);
});
