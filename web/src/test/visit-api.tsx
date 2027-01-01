import { render } from "@testing-library/react";
import { settings } from "@elite-cloak-room/config";
import { BookingFlowRoute, StepRoute } from "@/app/book/_flow/flow-route";
import type { BookingConfig } from "@/app/book/_flow/config";
import type {
  AddressInput,
  BookingPatch,
  BookingView,
  BookingVisit,
  SavedAddress,
} from "@/lib/api/booking-api";
import { bookingId, testConfig, WithSetup } from "./booking-fixtures";
import { fakeApi, json, me, problem, tokens, type Handler } from "./fake-api";
import { availabilityAnswer, hostel, newId, type AvailabilityOptions } from "./visit-fixtures";

/* A fake booking API for C3 and C4: addresses, availability and a PATCH that applies visits. */

export const GET = `GET /api/v1/bookings/${bookingId}`;
export const PATCH = `PATCH /api/v1/bookings/${bookingId}`;
export const AVAILABILITY = "GET /api/v1/availability";
export const ADDRESSES = "GET /api/v1/addresses";
export const CREATE_ADDRESS = "POST /api/v1/addresses";

/** Pick-ups from 12 May (today 10 May, free from 2 days ahead) to 8 Aug 2027. */
export const pickupWindow: AvailabilityOptions = {
  today: "2027-05-10",
  firstDate: "2027-05-12",
  lastDate: "2027-08-08",
};

function visitOf(
  kind: BookingVisit["kind"],
  choice: { date: string; slotId: string; addressId: string },
  addresses: SavedAddress[],
): BookingVisit {
  const slot = settings.visits.timeSlots.find(({ id }) => id === choice.slotId)!;
  const address = addresses.find(({ id }) => id === choice.addressId)!;
  return {
    kind,
    date: choice.date,
    slotId: slot.id,
    start: slot.start,
    end: slot.end,
    status: "SCHEDULED",
    addressId: address.id,
    address: {
      kind: address.kind,
      locationId: address.locationId,
      hostel: address.hostel,
      room: address.room,
      house: address.house,
      street: address.street,
      landmark: address.landmark,
      city: address.city,
      state: address.state,
      pinCode: address.pinCode,
    },
  };
}

const includedDays = settings.storage.includedDays;

function addDaysTo(date: string, days: number): string {
  const time = Date.parse(`${date}T00:00:00Z`) + days * 86_400_000;
  return new Date(time).toISOString().slice(0, 10);
}

export function visitApi(
  start: BookingView,
  {
    addresses: initial = [hostel],
    window = pickupWindow,
    returnWindow,
    overrides = {},
  }: {
    addresses?: SavedAddress[];
    window?: AvailabilityOptions;
    /** For RETURN calls; by default the day after the pick-up to its last possible return. */
    returnWindow?: (pickupDate: string) => AvailabilityOptions;
    overrides?: Record<string, Handler>;
  } = {},
) {
  let stored = start;
  let addresses = initial;
  const api = fakeApi({
    "POST /api/v1/auth/refresh": () => tokens("access-1"),
    "GET /api/v1/me": () => json(200, me),
    [GET]: () => json(200, stored),
    [ADDRESSES]: () => json(200, { addresses }),
    [CREATE_ADDRESS]: ({ body }) => {
      const input = body as AddressInput;
      const created: SavedAddress = {
        ...hostel,
        hostel: null,
        room: null,
        landmark: null,
        ...input,
        id: newId,
        label: null,
        isDefault: addresses.length === 0 || input.makeDefault === true,
      } as SavedAddress;
      addresses = [
        ...addresses.map((entry) => (created.isDefault ? { ...entry, isDefault: false } : entry)),
        created,
      ];
      return json(201, created);
    },
    [AVAILABILITY]: ({ query }) => {
      const pickupDate = query.get("pickupDate");
      const options =
        query.get("kind") === "RETURN" && pickupDate
          ? (returnWindow?.(pickupDate) ?? {
              today: window.today,
              firstDate: addDaysTo(pickupDate, 1),
              lastDate: addDaysTo(pickupDate, includedDays - 1 + settings.storage.maxExtraWeeks * 7),
            })
          : window;
      return json(200, availabilityAnswer(query, options));
    },
    [PATCH]: ({ body }) => {
      const { version, ...patch } = body as BookingPatch & { version: number };
      if (version !== stored.version) return problem(409, { reason: "booking-changed" });
      const next: BookingView = { ...stored, version: stored.version + 1 };
      if (patch.draftStep) next.draftStep = patch.draftStep;
      if (patch.pickup) {
        next.pickup = visitOf("PICKUP", patch.pickup, addresses);
        next.includedUntil = addDaysTo(patch.pickup.date, includedDays - 1);
      }
      if (patch.return) {
        if ("decideLater" in patch.return) {
          next.return = null;
          next.extraWeeks = patch.return.extraWeeks ?? 0;
        } else {
          next.return = visitOf("RETURN", patch.return, addresses);
          const after = Date.parse(patch.return.date) - Date.parse(next.includedUntil!);
          next.extraWeeks = Math.max(0, Math.ceil(after / 86_400_000 / 7));
        }
      }
      stored = next;
      return json(200, stored);
    },
    ...overrides,
  });
  return {
    ...api,
    get stored() {
      return stored;
    },
  };
}

export function renderStep(step: string, config: BookingConfig = testConfig()) {
  return render(
    <WithSetup config={config}>
      <BookingFlowRoute bookingId={bookingId}>
        <StepRoute step={step} />
      </BookingFlowRoute>
    </WithSetup>,
  );
}
