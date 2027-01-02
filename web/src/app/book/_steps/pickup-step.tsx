"use client";

import { useCallback, useEffect, useId, useRef, useState } from "react";
import { formatRupees } from "@elite-cloak-room/config/money";
import { Banner } from "@/components/ui/banner";
import { Icon } from "@/components/ui/icon";
import { messageForError } from "@/content/auth-errors";
import { isApiError } from "@/lib/api/api-error";
import type {
  Availability,
  AvailabilityDate,
  BookingView,
  IsoDate,
  SavedAddress,
} from "@/lib/api/booking-api";
import { useBookingFlow } from "../_flow/booking-flow-provider";
import { useBookingSetup } from "../_flow/config-context";
import { formatWeekdayDayMonth, monthOf, todayInIndia, type IsoMonth } from "../_flow/dates";
import { fill } from "../_flow/fill";
import { formatSlot } from "../_flow/format";
import { StepCard, StepHeading } from "../_flow/step-layout";
import type { StepDefinition, StepProps } from "../_flow/steps";
import { AddressDialog, CampusBox } from "./visit/address-dialog";
import { AddressList } from "./visit/address-list";
import { Calendar, isBookable, type DayLook, type LegendEntry } from "./visit/calendar";
import { SlotChips } from "./visit/slot-chips";
import { useAddresses } from "./visit/use-addresses";
import { useAvailability } from "./visit/use-availability";

type Choice = { addressId: string | null; date: IsoDate | null; slotId: string | null };

function choiceOf(booking: BookingView): Choice {
  return {
    addressId: booking.pickup?.addressId ?? null,
    date: booking.pickup?.date ?? null,
    slotId: booking.pickup?.slotId ?? null,
  };
}

function sameAsSaved(choice: Choice, booking: BookingView): boolean {
  return matches(choice, booking.pickup);
}

function matches(choice: Choice, saved: BookingView["pickup"]): boolean {
  return (
    saved !== null &&
    saved.addressId === choice.addressId &&
    saved.date === choice.date &&
    saved.slotId === choice.slotId
  );
}

/** The date the student chose, with the slots of its month (kept while other months are shown). */
type ChosenDay = { day: AvailabilityDate; timeSlots: Availability["timeSlots"] };

/**
 * C3 · Step 3 · Pick-up (2247:28). The pick-up address (the saved addresses, the default chosen
 * first, and D15 to add or edit one), the month calendar of `GET /api/v1/availability` (PICKUP) and
 * the time slots of the chosen date.
 *
 * The pick-up is saved (`PATCH` `pickup: {date, slotId, addressId}`) as soon as all three are
 * chosen, and again whenever one of them changes. A `slot-*` refusal of the API says why under the
 * slots, loads the dates again and asks for another slot (C9 "Slot just got full").
 */
function PickupStep({ step }: StepProps) {
  const { config, text } = useBookingSetup();
  const { booking, update, registerFlush, goTo } = useBookingFlow();
  const ids = useId();
  const book = useAddresses();
  const [choice, setChoice] = useState<Choice>(() => choiceOf(booking));
  const latest = useRef(choice);
  const [month, setMonth] = useState<IsoMonth>(() =>
    monthOf(booking.pickup?.date ?? todayInIndia()),
  );
  const availability = useAvailability("PICKUP", null, month);
  const [picked, setPicked] = useState<ChosenDay | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [slotProblem, setSlotProblem] = useState<string | null>(null);
  const [hint, setHint] = useState<string | null>(null);
  const [dialog, setDialog] = useState<{ open: boolean; editing: SavedAddress | null }>({
    open: false,
    editing: null,
  });
  const calendarBox = useRef<HTMLDivElement>(null);

  // A newer pick-up from the API (a save, or a reload after "booking-changed") is shown, unless
  // the student is in the middle of a change.
  const [seenPickup, setSeenPickup] = useState(booking.pickup);
  if (booking.pickup !== seenPickup) {
    setSeenPickup(booking.pickup);
    if (matches(choice, seenPickup)) setChoice(choiceOf(booking));
  }
  useEffect(() => {
    latest.current = choice;
  }, [choice]);

  const apply = useCallback((next: Choice) => {
    latest.current = next;
    setChoice(next);
  }, []);

  /** The address the pick-up goes to: the one chosen, otherwise the default (or the first). */
  const resolve = useCallback(
    (next: Choice): Choice => {
      if (book.status !== "ready") return next;
      if (next.addressId && book.addresses.some((address) => address.id === next.addressId)) {
        return next;
      }
      const fallback = book.addresses.find((address) => address.isDefault) ?? book.addresses[0];
      return { ...next, addressId: fallback?.id ?? null };
    },
    [book.addresses, book.status],
  );

  const data = availability.data;
  const timeSlots = availability.latest?.timeSlots;

  // Late in a month nothing may be bookable any more: open the month of the first free date once.
  const [movedToFirst, setMovedToFirst] = useState(false);
  if (
    !movedToFirst &&
    data &&
    choice.date === null &&
    data.firstDate &&
    monthOf(data.firstDate) > month &&
    !data.dates.some((entry) => isBookable(entry.state))
  ) {
    setMovedToFirst(true);
    setMonth(monthOf(data.firstDate));
  }
  const freshDay = data?.dates.find((entry) => entry.date === choice.date);
  // The date's slots from the newest answer of its month; kept while another month is shown.
  const chosenDay: ChosenDay | null =
    freshDay && data
      ? { day: freshDay, timeSlots: data.timeSlots }
      : picked && picked.day.date === choice.date
        ? picked
        : null;

  const save = useCallback(
    async (next: Choice): Promise<boolean> => {
      const { addressId, date, slotId } = next;
      if (!addressId || !date || !slotId) return false;
      setFailure(null);
      setSlotProblem(null);
      setHint(null);
      try {
        // null: the booking changed elsewhere and was loaded again; the flow's banner says so.
        return (await update({ pickup: { date, slotId, addressId } })) !== null;
      } catch (error) {
        if (isApiError(error) && error.reason?.startsWith("slot-") && error.visit !== "RETURN") {
          const slot = timeSlots?.find((entry) => entry.id === slotId);
          setSlotProblem(
            error.reason === "slot-full" && slot
              ? fill(text.slotFull, { slot: formatSlot(slot.start, slot.end) })
              : fill(text.slotRefused, { message: messageForError(error) }),
          );
          apply({ ...latest.current, slotId: null });
          availability.reload();
        } else if (isApiError(error) && error.reason === "address-not-found") {
          apply({ ...latest.current, addressId: null });
          book.reload();
          setFailure(error);
        } else {
          setFailure(error);
        }
        return false;
      }
    },
    [apply, availability, book, text, timeSlots, update],
  );

  const flush = useCallback(async (): Promise<boolean> => {
    const current = resolve(latest.current);
    if (sameAsSaved(current, booking)) return true;
    if (current.addressId && current.date && current.slotId) return save(current);
    setHint(!current.addressId ? text.chooseAddress : text.chooseSlot);
    return false;
  }, [booking, resolve, save, text]);

  useEffect(() => registerFlush(flush), [registerFlush, flush]);

  function choose(wanted: Choice) {
    const next = resolve(wanted);
    apply(next);
    setHint(null);
    if (next.addressId && next.date && next.slotId && !sameAsSaved(next, booking)) void save(next);
  }

  function chooseDate(day: AvailabilityDate) {
    if (!data) return;
    setPicked({ day, timeSlots: data.timeSlots });
    setSlotProblem(null);
    const keepSlot = day.slots.some(
      (slot) => slot.id === latest.current.slotId && isBookable(slot.state),
    );
    // A new date asks for its slot again, unless the same slot is free there too.
    choose({ ...latest.current, date: day.date, slotId: keepSlot ? latest.current.slotId : null });
  }

  const rules = config.visitRules;
  const sameDayPrice = formatRupees(rules.sameDay.pricePaise);
  const ruleLine = [
    text.pickupRuleFree,
    rules.sameDay.available && fill(text.pickupRuleSameDay, { price: sameDayPrice }),
    rules.earlyBird.available &&
      fill(text.pickupRuleEarlyBird, {
        days: rules.earlyBird.fromDaysAhead,
        percent: rules.earlyBird.percent,
      }),
  ]
    .filter(Boolean)
    .join(" · ");

  function look(day: AvailabilityDate, selected: boolean): DayLook {
    const sameDay = day.notice === "SAME_DAY";
    // Only while the switch is on: no promise of a discount the server would not give.
    const earlyBird =
      rules.earlyBird.available && day.daysAhead >= rules.earlyBird.fromDaysAhead;
    const description = [
      sameDay && fill(text.dateSameDay, { price: sameDayPrice }),
      day.notice === "FREE" && text.dateFree,
      earlyBird && fill(text.dateEarlyBird, { percent: rules.earlyBird.percent }),
    ]
      .filter(Boolean)
      .join(", ");
    if (!isBookable(day.state)) {
      return day.state === "FULL" ? { note: { text: text.dayFull, tone: "muted" } } : {};
    }
    if (selected) {
      return {
        description,
        note:
          day.notice === "FREE"
            ? { text: text.dayFree, tone: "muted" }
            : sameDay
              ? { text: fill(text.daySameDay, { price: sameDayPrice }), tone: "muted" }
              : undefined,
      };
    }
    if (sameDay) {
      return {
        accent: "today",
        description,
        note: { text: fill(text.daySameDay, { price: sameDayPrice }), tone: "coral" },
      };
    }
    if (earlyBird) {
      return {
        accent: "early",
        description,
        note: { text: fill(text.dayEarlyBird, { percent: rules.earlyBird.percent }), tone: "success" },
      };
    }
    if (day.state === "FEW_LEFT") {
      return { description, note: { text: text.dayFewLeft, tone: "warning" } };
    }
    return { description };
  }

  const legend: LegendEntry[] = [
    { id: "selected", swatch: "bg-navy", label: text.legendSelected },
    ...(rules.sameDay.available
      ? [{ id: "today", swatch: "bg-coral-soft", label: fill(text.legendToday, { price: sameDayPrice }) }]
      : []),
    { id: "unavailable", swatch: "bg-line-strong", label: text.legendUnavailable },
    ...(rules.earlyBird.available
      ? [
          {
            id: "early",
            swatch: "bg-success",
            label: fill(text.legendEarlyBird, {
              percent: rules.earlyBird.percent,
              days: rules.earlyBird.fromDaysAhead,
            }),
          },
        ]
      : []),
  ];

  const today = availability.latest?.today ?? todayInIndia();
  const minMonth = monthOf(today) < month ? monthOf(today) : month;
  const lastDate = availability.latest?.lastDate;
  const maxMonth = lastDate && monthOf(lastDate) > month ? monthOf(lastDate) : month;
  const shownAddress = resolve(choice).addressId;
  const slotTitleId = `${ids}-slots`;

  return (
    <>
      <StepHeading
        eyebrow={fill(text.stepOf, { step, total: 5 })}
        title={text.pickupTitle}
        lead={text.pickupLead}
      />

      {failure !== null && <Banner>{messageForError(failure)}</Banner>}

      <StepCard aria-labelledby={`${ids}-address`} className="gap-4">
        <h2 id={`${ids}-address`} className="text-lead leading-tight font-bold text-ink">
          {text.pickupAddressTitle}
        </h2>
        <div className="flex w-full flex-col gap-2">
          <p id={`${ids}-campus`} className="text-label leading-tight font-medium text-muted">
            {text.campusLabel}
          </p>
          <CampusBox labelledBy={`${ids}-campus`} />
        </div>
        <AddressList
          legend={text.savedAddressesLabel}
          book={book}
          selectedId={shownAddress}
          onSelect={(address) => choose({ ...latest.current, addressId: address.id })}
          onAdd={() => setDialog({ open: true, editing: null })}
          onEdit={(address) => setDialog({ open: true, editing: address })}
          onRetry={book.reload}
        />
      </StepCard>

      <StepCard aria-labelledby={`${ids}-date`} className="gap-4">
        <div className="flex flex-col gap-1">
          <h2 id={`${ids}-date`} className="text-lead leading-tight font-bold text-ink">
            {text.pickupDateTitle}
          </h2>
          <p id={`${ids}-rules`} className="text-body-sm leading-tight text-muted">
            {ruleLine}
          </p>
        </div>
        <div ref={calendarBox} className="w-full">
          <Calendar
            month={month}
            onMonthChange={setMonth}
            minMonth={minMonth}
            maxMonth={maxMonth}
            availability={availability}
            selected={choice.date}
            onSelect={chooseDate}
            look={look}
            legend={legend}
            describedBy={`${ids}-rules`}
          />
        </div>
      </StepCard>

      <StepCard aria-labelledby={slotTitleId} className="gap-4">
        <div className="flex flex-col gap-1">
          <h2 id={slotTitleId} className="text-lead leading-tight font-bold text-ink">
            {text.timeSlotTitle}
          </h2>
          <p className="text-body-sm leading-tight text-muted">
            {choice.date ? formatWeekdayDayMonth(choice.date) : text.chooseDateFirst}
          </p>
        </div>
        {slotProblem && (
          <Banner className="flex items-start gap-2.5">
            <Icon name="help" size={18} className="mt-px shrink-0" />
            <span>{slotProblem}</span>
          </Banner>
        )}
        {hint && <Banner tone="info">{hint}</Banner>}
        {chosenDay && (
          <SlotChips
            timeSlots={chosenDay.timeSlots}
            day={chosenDay.day}
            selected={choice.slotId}
            onSelect={(slotId) => choose({ ...latest.current, slotId })}
            labelledBy={slotTitleId}
          />
        )}
        {slotProblem && (
          <button
            type="button"
            onClick={() =>
              calendarBox.current?.querySelector<HTMLElement>('[data-date][tabindex="0"]')?.focus()
            }
            className="cursor-pointer rounded-xs text-body-sm leading-tight font-bold text-coral hover:underline"
          >
            {text.tryAnotherDate}
          </button>
        )}
      </StepCard>

      <button
        type="button"
        onClick={() => void goTo(2)}
        className="cursor-pointer rounded-xs text-body-md leading-tight font-bold text-muted hover:underline"
      >
        {text.backToItems}
      </button>

      <AddressDialog
        open={dialog.open}
        editing={dialog.editing}
        first={book.addresses.length === 0}
        onClose={() => setDialog((previous) => ({ ...previous, open: false }))}
        onSaved={(address) => {
          book.put(address);
          setDialog((previous) => ({ ...previous, open: false }));
          const next = { ...latest.current, addressId: address.id };
          // An edit of the chosen address is saved again, so the booking keeps its new text.
          if (dialog.editing?.id === address.id && sameAsSaved(next, booking)) {
            void save(next);
          } else {
            choose(next);
          }
        }}
      />
    </>
  );
}

export const pickupStep: StepDefinition = {
  step: 3,
  built: true,
  Component: PickupStep,
  canContinue: (booking) => booking.pickup !== null,
};
