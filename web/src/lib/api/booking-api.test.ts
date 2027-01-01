import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { bookingId, draft, priceKeysIn } from "@/test/booking-fixtures";
import { fakeApi, json, noContent, problem, tokens } from "@/test/fake-api";
import { ApiError } from "./api-error";
import {
  cancelBooking,
  createAddress,
  createBooking,
  deleteAddress,
  getAvailability,
  getBooking,
  listAddresses,
  listBookings,
  quoteBooking,
  startPayment,
  updateAddress,
  updateBooking,
  verifyPayment,
} from "./booking-api";
import { resetClientForTests } from "./client";

const REFRESH = "POST /api/v1/auth/refresh";
const addressId = "3f2b8c1e-0000-4000-8000-00000000a001";

beforeEach(() => resetClientForTests());
afterEach(() => vi.unstubAllGlobals());

test("createBooking tells a resumed draft (200) from a new one (201)", async () => {
  const api = fakeApi({
    [REFRESH]: () => tokens("access-1"),
    "POST /api/v1/bookings": ({ body }) =>
      (body as { resumeDraft?: boolean }).resumeDraft ? json(200, draft()) : json(201, draft()),
  });
  await expect(
    createBooking({ plan: "BASIC", locationId: "lpu", resumeDraft: true }),
  ).resolves.toMatchObject({ resumed: true, booking: { id: bookingId } });
  await expect(createBooking({ plan: "BASIC", locationId: "lpu" })).resolves.toMatchObject({
    resumed: false,
  });
  const [first] = api.callsTo("POST /api/v1/bookings");
  expect(first?.body).toEqual({ plan: "BASIC", locationId: "lpu", resumeDraft: true });
  expect(first?.authorization).toBe("Bearer access-1");
  expect(first?.credentials).toBe("omit");
});

test("every booking address is called with its method, path and body, and the token", async () => {
  const booking = draft();
  const api = fakeApi({
    [REFRESH]: () => tokens("access-1"),
    "GET /api/v1/bookings": () => json(200, { bookings: [], nextBefore: null }),
    [`GET /api/v1/bookings/${bookingId}`]: () => json(200, booking),
    [`PATCH /api/v1/bookings/${bookingId}`]: () => json(200, { ...booking, version: 2 }),
    [`POST /api/v1/bookings/${bookingId}/quote`]: () => json(200, booking),
    [`POST /api/v1/bookings/${bookingId}/cancel`]: () => json(200, booking),
    [`POST /api/v1/bookings/${bookingId}/payments`]: () =>
      json(200, { keyId: "rzp_test_x", orderId: "order_1", amountPaise: 55900, currency: "INR", bookingReference: "ECR-7K3M9QXD", prefill: { name: "Rahul" } }),
    [`POST /api/v1/bookings/${bookingId}/payments/verify`]: () => json(200, { status: "processing" }),
    "GET /api/v1/addresses": () => json(200, { addresses: [] }),
    "POST /api/v1/addresses": () => json(201, {}),
    [`PATCH /api/v1/addresses/${addressId}`]: () => json(200, {}),
    [`DELETE /api/v1/addresses/${addressId}`]: noContent,
    "GET /api/v1/availability": () => json(200, { dates: [] }),
  });

  await listBookings({ limit: 20 });
  await getBooking(bookingId);
  await updateBooking(bookingId, 1, { addOns: { cycle: 1 }, draftStep: 2 });
  await quoteBooking(bookingId, 2);
  await cancelBooking(bookingId, 3);
  await startPayment(bookingId);
  await verifyPayment(bookingId, {
    razorpay_order_id: "order_1",
    razorpay_payment_id: "pay_1",
    razorpay_signature: "sig",
  });
  await expect(listAddresses()).resolves.toEqual([]);
  await createAddress({ kind: "HOSTEL", locationId: "lpu", hostel: "BH-4", room: "512" });
  await updateAddress(addressId, { makeDefault: true });
  await expect(deleteAddress(addressId)).resolves.toBeUndefined();
  await getAvailability({ kind: "RETURN", from: "2027-03-01", to: "2027-03-31", pickupDate: "2027-01-10" });

  expect(api.calls.map(({ method, path, body }) => [method, path, body])).toEqual([
    ["POST", "/api/v1/auth/refresh", undefined],
    ["GET", "/api/v1/bookings", undefined],
    ["GET", `/api/v1/bookings/${bookingId}`, undefined],
    ["PATCH", `/api/v1/bookings/${bookingId}`, { addOns: { cycle: 1 }, draftStep: 2, version: 1 }],
    ["POST", `/api/v1/bookings/${bookingId}/quote`, { version: 2 }],
    ["POST", `/api/v1/bookings/${bookingId}/cancel`, { version: 3 }],
    ["POST", `/api/v1/bookings/${bookingId}/payments`, undefined],
    [
      "POST",
      `/api/v1/bookings/${bookingId}/payments/verify`,
      { razorpay_order_id: "order_1", razorpay_payment_id: "pay_1", razorpay_signature: "sig" },
    ],
    ["GET", "/api/v1/addresses", undefined],
    ["POST", "/api/v1/addresses", { kind: "HOSTEL", locationId: "lpu", hostel: "BH-4", room: "512" }],
    ["PATCH", `/api/v1/addresses/${addressId}`, { makeDefault: true }],
    ["DELETE", `/api/v1/addresses/${addressId}`, undefined],
    ["GET", "/api/v1/availability", undefined],
  ]);
  for (const call of api.calls.slice(1)) {
    expect(call.authorization).toBe("Bearer access-1");
    expect(priceKeysIn(call.body)).toEqual([]);
  }
  // The query strings.
  const urls = api.fetchMock.mock.calls.map(([input]) => String(input));
  expect(urls).toContain("http://localhost:8080/api/v1/bookings?limit=20");
  expect(urls).toContain(
    "http://localhost:8080/api/v1/availability?kind=RETURN&from=2027-03-01&to=2027-03-31&pickupDate=2027-01-10",
  );
});

test("an id that is not a UUID is refused before anything is sent", async () => {
  const api = fakeApi({ [REFRESH]: () => tokens("access-1") });
  expect(() => getBooking("../me")).toThrow(TypeError);
  expect(() => updateBooking("abc", 1, {})).toThrow(TypeError);
  expect(() => listBookings({ before: "x?y" })).toThrow(TypeError);
  expect(api.calls).toEqual([]);
});

test("a version conflict is an ApiError with its reason; a slot error names its visit", async () => {
  fakeApi({
    [REFRESH]: () => tokens("access-1"),
    [`PATCH /api/v1/bookings/${bookingId}`]: () => problem(409, { reason: "booking-changed" }),
    [`POST /api/v1/bookings/${bookingId}/quote`]: () =>
      problem(409, { reason: "slot-full", visit: "PICKUP" }),
  });
  await expect(updateBooking(bookingId, 1, { packing: false })).rejects.toMatchObject({
    status: 409,
    reason: "booking-changed",
  });
  const error = await quoteBooking(bookingId, 1).catch((e: unknown) => e);
  expect(error).toBeInstanceOf(ApiError);
  expect(error).toMatchObject({ reason: "slot-full", visit: "PICKUP" });
});
