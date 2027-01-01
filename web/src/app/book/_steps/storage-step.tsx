"use client";

import { useCallback, useEffect, useId, useRef, useState } from "react";
import { formatRupees } from "@elite-cloak-room/config/money";
import { Badge } from "@/components/ui/badge";
import { Banner } from "@/components/ui/banner";
import { Checkbox } from "@/components/ui/checkbox";
import { Icon } from "@/components/ui/icon";
import { messageForError } from "@/content/auth-errors";
import { isApiError } from "@/lib/api/api-error";
import type {
  Availability,
  AvailabilityDate,
  BookingPatch,
  BookingView,
  IsoDate,
  SavedAddress,
} from "@/lib/api/booking-api";
import { cn } from "@/lib/cn";
import { useBookingFlow } from "../_flow/booking-flow-provider";
import { BookingSummary } from "../_flow/booking-summary";
import { useBookingSetup } from "../_flow/config-context";
import { QuantityStepper } from "../_flow/controls";
import {
  addDays,
  formatDayMonthYear,
  formatWeekdayDayMonth,
  lastIncludedDay,
  monthOf,
  type IsoMonth,
} from "../_flow/dates";
import { fill } from "../_flow/fill";
import { formatDayMonth, formatShortAddress, formatSlot } from "../_flow/format";
import { ContinueButton } from "../_flow/step-screen";
import { StepCard, StepHeading } from "../_flow/step-layout";
import type { StepDefinition, StepProps } from "../_flow/steps";
import { saveDelayMs } from "./items-step";
import { AddressDialog } from "./visit/address-dialog";
import { AddressList, RadioMark } from "./visit/address-list";
import { Calendar, isBookable, type DayLook, type LegendEntry } from "./visit/calendar";
import { SlotChips } from "./visit/slot-chips";
import { useAddresses } from "./visit/use-addresses";
import { useAvailability } from "./visit/use-availability";

type Mode = "later" | "date";

type ReturnChoice = {
  mode: Mode;
  /** The extra weeks bought by hand with "Decide later". */
  weeks: number;
  date: IsoDate | null;
  slotId: string | null;
  /** The drop-off goes to the pick-up address. */
  samePlace: boolean;
  /** The other address, when `samePlace` is false. */
  addressId: string | null;
};

function choiceOf(booking: BookingView): ReturnChoice {
  const visit = booking.return;
  const pickupAddress = booking.pickup?.addressId ?? null;
  return {
    mode: visit ? "date" : "later",
    weeks: visit ? 0 : booking.extraWeeks,
    date: visit?.date ?? null,
    slotId: visit?.slotId ?? null,
    samePlace: pickupAddress !== null && (!visit || visit.addressId === pickupAddress),
    addressId: visit && visit.addressId !== pickupAddress ? visit.addressId : null,
  };
}

/** The saved address the drop-off goes to. */
function addressOf(choice: ReturnChoice, booking: BookingView): string | null {
  return choice.samePlace ? (booking.pickup?.addressId ?? null) : choice.addressId;
}

/** The change this choice needs, or null when the booking has it already (or it is not complete). */
function patchFor(choice: ReturnChoice, booking: BookingView): BookingPatch | null {
  if (choice.mode === "later") {
    if (booking.return === null && booking.extraWeeks === choice.weeks) return null;
    return { return: { decideLater: true, extraWeeks: choice.weeks } };
  }
  const addressId = addressOf(choice, booking);
  if (!choice.date || !choice.slotId || !addressId) return null;
  const saved = booking.return;
  if (
    saved &&
    saved.date === choice.date &&
    saved.slotId === choice.slotId &&
    saved.addressId === addressId
  ) {
    return null;
  }
  return { return: { date: choice.date, slotId: choice.slotId, addressId } };
}

/** Whether the student has chosen something that is not saved yet and cannot be saved as it is. */
function isIncomplete(choice: ReturnChoice, booking: BookingView): boolean {
  return choice.mode === "date" && patchFor(choice, booking) === null && !dateSaved(choice, booking);
}

function dateSaved(choice: ReturnChoice, booking: BookingView): boolean {
  const saved = booking.return;
  return (
    saved !== null &&
    saved.date === choice.date &&
    saved.slotId === choice.slotId &&
    saved.addressId === addressOf(choice, booking)
  );
}

type ChosenDay = { day: AvailabilityDate; timeSlots: Availability["timeSlots"] };

/**
 * C4 · Step 4 · Storage & return (2247:385). The included days from the pick-up date (the pick-up
 * is day 1, as the backend counts: 60 days from 15 May end on 13 Jul), then "Decide later" (with
 * extra weeks bought by hand) or "Pick a date now": a RETURN calendar of the availability API
 * (dates inside the included days, the last one, and those that add extra weeks), its time slots
 * and the drop-off address (the pick-up address, or another saved one).
 *
 * Saving: "Decide later" at once and 0.8 s after the last click on the extra weeks
 * (`return: {decideLater: true, extraWeeks}`); a date once date, slot and address are chosen
 * (`return: {date, slotId, addressId}`, the server works out its extra weeks). The summary's
 * estimate follows every click (`setPreview({ extraWeeks })`); the server prices it at step 5.
 */
function StorageStep({ step }: StepProps) {
  const { config, text } = useBookingSetup();
  const { booking, update, registerFlush, goTo, setPreview } = useBookingFlow();
  const ids = useId();
  const pickup = booking.pickup;
  const book = useAddresses();
  const [choice, setChoice] = useState<ReturnChoice>(() => choiceOf(booking));
  const latest = useRef(choice);
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const includedUntil =
    booking.includedUntil ?? (pickup ? lastIncludedDay(pickup.date, booking.storageDays) : null);
  const [month, setMonth] = useState<IsoMonth>(() =>
    monthOf(booking.return?.date ?? includedUntil ?? pickup?.date ?? "2000-01-01"),
  );
  const availability = useAvailability(
    "RETURN",
    choice.mode === "date" && pickup ? pickup.date : null,
    month,
  );
  const [picked, setPicked] = useState<ChosenDay | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [slotProblem, setSlotProblem] = useState<string | null>(null);
  const [hint, setHint] = useState<string | null>(null);
  const [dialog, setDialog] = useState<{ open: boolean; editing: SavedAddress | null }>({
    open: false,
    editing: null,
  });
  const calendarBox = useRef<HTMLDivElement>(null);

  const apply = useCallback((next: ReturnChoice) => {
    latest.current = next;
    setChoice(next);
  }, []);

  // A newer return from the API (a save, or a reload after "booking-changed") is shown, unless
  // the student is in the middle of a change.
  const [seen, setSeen] = useState(booking);
  if (booking !== seen) {
    setSeen(booking);
    if (patchFor(choice, seen) === null && !isIncomplete(choice, seen)) setChoice(choiceOf(booking));
  }
  useEffect(() => {
    latest.current = choice;
  }, [choice]);

  const data = availability.data;
  const timeSlots = availability.latest?.timeSlots;
  const freshDay = data?.dates.find((entry) => entry.date === choice.date);
  const chosenDay: ChosenDay | null =
    freshDay && data
      ? { day: freshDay, timeSlots: data.timeSlots }
      : picked && picked.day.date === choice.date
        ? picked
        : null;
  const dateWeeks =
    chosenDay?.day.extraWeeks ?? (booking.return && booking.return.date === choice.date ? booking.extraWeeks : 0);
  const shownWeeks = choice.mode === "later" ? choice.weeks : dateWeeks;

  useEffect(() => {
    setPreview({ extraWeeks: shownWeeks });
  }, [setPreview, shownWeeks]);
  useEffect(() => () => setPreview(null), [setPreview]);

  const save = useCallback(
    async (next: ReturnChoice): Promise<boolean> => {
      clearTimeout(timer.current);
      const patch = patchFor(next, booking);
      if (!patch) return true;
      setFailure(null);
      setSlotProblem(null);
      setHint(null);
      try {
        await update(patch);
        return true;
      } catch (error) {
        if (isApiError(error) && error.reason?.startsWith("slot-")) {
          const slot = timeSlots?.find((entry) => entry.id === next.slotId);
          setSlotProblem(
            error.reason === "slot-full" && slot
              ? fill(text.slotFull, { slot: formatSlot(slot.start, slot.end) })
              : fill(text.slotRefused, { message: messageForError(error) }),
          );
          apply({ ...latest.current, slotId: null });
          availability.reload();
        } else if (isApiError(error) && error.reason === "address-not-found") {
          apply({ ...latest.current, addressId: null, samePlace: false });
          book.reload();
          setFailure(error);
        } else {
          setFailure(error);
        }
        return false;
      }
    },
    [apply, availability, book, booking, text, timeSlots, update],
  );

  const flush = useCallback(async (): Promise<boolean> => {
    const current = latest.current;
    if (isIncomplete(current, booking)) {
      setHint(
        current.date && current.slotId && !addressOf(current, booking)
          ? text.chooseReturnAddress
          : text.chooseReturnSlot,
      );
      return false;
    }
    return save(current);
  }, [booking, save, text]);

  useEffect(() => registerFlush(flush), [registerFlush, flush]);

  // Leaving the step another way (the browser's Back) still sends the extra weeks.
  const saveRef = useRef(save);
  useEffect(() => {
    saveRef.current = save;
  }, [save]);
  useEffect(
    () => () => {
      if (timer.current) {
        clearTimeout(timer.current);
        void saveRef.current(latest.current);
      }
    },
    [],
  );

  function choose(next: ReturnChoice, delay: number | null = null) {
    apply(next);
    setHint(null);
    clearTimeout(timer.current);
    timer.current = undefined;
    if (isIncomplete(next, booking)) return;
    if (delay === null) void save(next);
    else
      timer.current = setTimeout(() => {
        timer.current = undefined;
        void save(latest.current);
      }, delay);
  }

  function chooseDate(day: AvailabilityDate) {
    if (!data) return;
    setPicked({ day, timeSlots: data.timeSlots });
    setSlotProblem(null);
    const keepSlot = day.slots.some(
      (slot) => slot.id === latest.current.slotId && isBookable(slot.state),
    );
    choose({ ...latest.current, date: day.date, slotId: keepSlot ? latest.current.slotId : null });
  }

  if (!pickup || !includedUntil) return null;

  const rules = config.visitRules;
  const lastDate = addDays(pickup.date, booking.storageDays - 1 + rules.maxExtraWeeks * 7);
  const minMonth = monthOf(addDays(pickup.date, 1));
  const maxMonth = monthOf(lastDate);
  const untilText = formatDayMonth(includedUntil);
  const weeksText = (weeks: number) =>
    fill(weeks === 1 ? text.extraWeek : text.extraWeeks, { weeks });

  function look(day: AvailabilityDate, selected: boolean): DayLook {
    const weeks = day.extraWeeks ?? 0;
    const lastDay = day.date === includedUntil;
    const description = [
      lastDay && text.dateLastIncluded,
      weeks > 0 && (weeks === 1 ? text.dateExtraWeek : fill(text.dateExtraWeeks, { weeks })),
    ]
      .filter(Boolean)
      .join(", ");
    if (!isBookable(day.state)) {
      return day.state === "FULL" ? { description, note: { text: text.dayFull, tone: "muted" } } : {};
    }
    const weekNote = weeks > 0 ? fill(text.dayExtraWeeks, { weeks }) : null;
    if (selected) {
      return {
        description,
        note: { text: weekNote ?? (lastDay ? text.dayLastIncluded : text.dayFree), tone: "muted" },
      };
    }
    if (lastDay) return { accent: "last-day", description, note: { text: text.dayLastIncluded, tone: "coral" } };
    if (weekNote) return { description, note: { text: weekNote, tone: "warning" } };
    if (day.state === "FEW_LEFT") return { description, note: { text: text.dayFewLeft, tone: "warning" } };
    return { description };
  }

  const legend: LegendEntry[] = [
    { id: "selected", swatch: "bg-navy", label: text.legendSelected },
    { id: "last", swatch: "bg-coral", label: fill(text.legendLastDay, { until: untilText }) },
    { id: "extra", swatch: "bg-warning", label: text.legendExtraWeeks },
    { id: "unavailable", swatch: "bg-line-strong", label: text.legendUnavailable },
  ];

  const slotTitleId = `${ids}-slots`;
  const pickupAddressText = formatShortAddress(pickup.address);

  return (
    <>
      <StepHeading
        eyebrow={fill(text.stepOf, { step, total: 5 })}
        title={text.storageTitle}
        lead={text.storageLead}
      />

      {failure !== null && <Banner>{messageForError(failure)}</Banner>}

      <StepCard aria-labelledby={`${ids}-period`} className="gap-4">
        <h2 id={`${ids}-period`} className="text-lead leading-tight font-bold text-ink">
          {text.storagePeriodTitle}
        </h2>
        <div className="flex w-full items-center justify-between gap-4">
          <div className="flex flex-col gap-1 leading-tight">
            <p className="text-body leading-tight font-bold text-navy">{text.daysIncluded}</p>
            <p className="text-body-sm leading-tight text-muted">
              {fill(text.includedRange, {
                from: formatDayMonth(pickup.date),
                until: formatDayMonthYear(includedUntil),
              })}
            </p>
          </div>
          <Badge tone="success" size="sm">
            {text.included}
          </Badge>
        </div>
        <div className="flex w-full items-center justify-between gap-4 border-t border-divider pt-3">
          <div className="flex flex-col gap-0.5 leading-tight">
            <p className="text-body-md leading-tight font-bold text-ink">{text.extraWeeksTitle}</p>
            <p id={`${ids}-weeks-hint`} className="text-label leading-tight text-muted">
              {choice.mode === "later" ? text.extraWeeksHint : text.extraWeeksFromDate}
            </p>
          </div>
          <QuantityStepper
            label={text.extraWeeksTitle}
            value={shownWeeks}
            max={rules.maxExtraWeeks}
            disabled={choice.mode === "date"}
            addLabel={text.addOne}
            removeLabel={text.removeOne}
            onChange={(weeks) => choose({ ...latest.current, weeks }, saveDelayMs)}
          />
        </div>
      </StepCard>

      <StepCard aria-labelledby={`${ids}-when`} className="gap-4">
        <h2 id={`${ids}-when`} className="text-lead leading-tight font-bold text-ink">
          {text.returnChoiceTitle}
        </h2>
        <fieldset className="flex w-full flex-col gap-4">
          <legend className="sr-only">{text.returnChoiceTitle}</legend>
          {(
            [
              ["later", text.decideLaterTitle, text.decideLaterText],
              ["date", text.pickDateTitle, text.pickDateText],
            ] as const
          ).map(([mode, title, detail]) => {
            const checked = choice.mode === mode;
            return (
              <label
                key={mode}
                className={cn(
                  "flex w-full cursor-pointer items-start gap-4 rounded-xl px-5 py-4.5 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-navy",
                  checked
                    ? "border border-navy bg-lavender-soft inset-ring inset-ring-navy"
                    : "border border-line bg-white",
                )}
              >
                <input
                  type="radio"
                  name={`${ids}-mode`}
                  value={mode}
                  checked={checked}
                  onChange={() => choose({ ...latest.current, mode })}
                  className="sr-only"
                />
                <RadioMark checked={checked} />
                <span className="flex min-w-0 flex-col gap-1">
                  <span className="text-body leading-tight font-bold text-ink">{title}</span>
                  <span className="text-body-sm text-muted">{detail}</span>
                </span>
              </label>
            );
          })}
        </fieldset>
      </StepCard>

      {choice.mode === "date" && (
        <>
          <StepCard aria-labelledby={`${ids}-date`} className="gap-4">
            <div className="flex flex-col gap-1">
              <h2 id={`${ids}-date`} className="text-lead leading-tight font-bold text-ink">
                {text.returnDateTitle}
              </h2>
              <p id={`${ids}-date-lead`} className="text-body-sm leading-tight text-muted">
                {fill(text.returnDateLead, { until: untilText })}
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
                describedBy={`${ids}-date-lead`}
              />
            </div>
            {choice.date && (
              <p
                aria-live="polite"
                className={cn(
                  "flex w-full items-start gap-2.5 rounded-md px-3.5 py-3 text-label",
                  dateWeeks > 0 ? "bg-warning-soft text-ink" : "bg-success-soft text-success-strong",
                )}
              >
                <Icon name="calendar" size={16} className="mt-px shrink-0" />
                {dateWeeks > 0
                  ? fill(text.extraWeeksNote, {
                      days: booking.storageDays,
                      weeks: weeksText(dateWeeks),
                      price: formatRupees(dateWeeks * rules.extraWeekPaise),
                    })
                  : fill(text.insideIncludedNote, { days: booking.storageDays })}
              </p>
            )}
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
                  calendarBox.current
                    ?.querySelector<HTMLElement>('[data-date][tabindex="0"]')
                    ?.focus()
                }
                className="cursor-pointer rounded-xs text-body-sm leading-tight font-bold text-coral hover:underline"
              >
                {text.tryAnotherDate}
              </button>
            )}
          </StepCard>

          <StepCard aria-labelledby={`${ids}-address`} className="gap-4">
            <h2 id={`${ids}-address`} className="text-lead leading-tight font-bold text-ink">
              {text.returnAddressTitle}
            </h2>
            {pickup.addressId !== null && (
              <Checkbox
                size="md"
                label={fill(text.sameAsPickup, { address: pickupAddressText })}
                checked={choice.samePlace}
                onChange={(event) => {
                  const samePlace = event.target.checked;
                  const fallback =
                    latest.current.addressId ??
                    book.addresses.find((address) => address.id !== pickup.addressId)?.id ??
                    null;
                  choose({ ...latest.current, samePlace, addressId: samePlace ? null : fallback });
                }}
                className="[&_label]:text-body-md [&_label]:text-ink"
              />
            )}
            {!choice.samePlace && (
              <AddressList
                legend={text.savedAddressesLabel}
                book={book}
                selectedId={choice.addressId}
                onSelect={(address) =>
                  choose({
                    ...latest.current,
                    addressId: address.id,
                    samePlace: address.id === pickup.addressId,
                  })
                }
                onAdd={() => setDialog({ open: true, editing: null })}
                onEdit={(address) => setDialog({ open: true, editing: address })}
                onRetry={book.reload}
              />
            )}
            <p className="text-label leading-tight text-muted">{text.returnAddressNote}</p>
          </StepCard>
        </>
      )}

      {hint && <Banner tone="info">{hint}</Banner>}

      <button
        type="button"
        onClick={() => void goTo(3)}
        className="cursor-pointer rounded-xs text-body-md leading-tight font-bold text-muted hover:underline"
      >
        {text.backToPickup}
      </button>

      <AddressDialog
        open={dialog.open}
        editing={dialog.editing}
        first={book.addresses.length === 0}
        onClose={() => setDialog((previous) => ({ ...previous, open: false }))}
        onSaved={(address) => {
          book.put(address);
          setDialog((previous) => ({ ...previous, open: false }));
          choose({
            ...latest.current,
            addressId: address.id,
            samePlace: address.id === pickup.addressId,
          });
        }}
      />
    </>
  );
}

/** "Your booking" with C4's "Continue to review". */
function StorageAside({ step }: StepProps) {
  const { text } = useBookingSetup();
  return <BookingSummary action={<ContinueButton step={step} label={text.continueToReview} />} />;
}

export const storageStep: StepDefinition = {
  step: 4,
  built: true,
  Component: StorageStep,
  // The API shows "Decide later" as `return: null`, the same as a return not chosen yet, so the
  // step asks only for the pick-up; an unsaved "Pick a date now" keeps Continue from leaving (flush).
  canContinue: (booking) => booking.pickup !== null,
  Aside: StorageAside,
};
