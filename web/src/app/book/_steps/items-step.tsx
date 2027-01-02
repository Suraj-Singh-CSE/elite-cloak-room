"use client";

import { useCallback, useEffect, useId, useRef, useState, type ReactNode } from "react";
import { formatRupees } from "@elite-cloak-room/config/money";
import { Banner } from "@/components/ui/banner";
import { Badge } from "@/components/ui/badge";
import { FieldMessage, fieldAria, fieldBoxClasses, fieldTextClasses } from "@/components/ui/field";
import { messageForError } from "@/content/auth-errors";
import { isApiError } from "@/lib/api/api-error";
import type { BookingPatch, BookingView } from "@/lib/api/booking-api";
import { cn } from "@/lib/cn";
import { useBookingFlow } from "../_flow/booking-flow-provider";
import { useBookingSetup } from "../_flow/config-context";
import { QuantityStepper, Switch } from "../_flow/controls";
import { fill } from "../_flow/fill";
import { StepCard, StepHeading } from "../_flow/step-layout";
import type { StepDefinition, StepProps } from "../_flow/steps";

/** How long after the last click the add-ons are sent: one change for a burst of clicks. */
export const saveDelayMs = 800;

type Choices = { addOns: Record<string, number>; packing: boolean; note: string };
type Field = keyof Choices;
type SaveState = { kind: "idle" | "saving" | "saved" } | { kind: "failed"; error: unknown };

function choicesOf(booking: BookingView): Choices {
  return { addOns: booking.addOns, packing: booking.packing, note: booking.customerNote ?? "" };
}

/** Only the add-ons that are chosen: the API replaces the add-ons as a whole. */
function chosenAddOns(addOns: Record<string, number>): Record<string, number> {
  return Object.fromEntries(Object.entries(addOns).filter(([, quantity]) => quantity > 0));
}

/** Errors a second try can fix: no network, a limit, the server. The others undo the change. */
function canRetry(error: unknown): boolean {
  return !isApiError(error) || error.status === 0 || error.status === 429 || error.status >= 500;
}

function Row({ title, hint, hintId, children }: {
  title: string;
  hint: ReactNode;
  hintId?: string;
  children: ReactNode;
}) {
  return (
    <li className="flex w-full items-center justify-between gap-4 border-t border-divider py-3">
      <div className="flex min-w-0 flex-col gap-0.5">
        <span className="text-body-md leading-tight font-bold text-ink">{title}</span>
        <span id={hintId} className="text-label leading-tight text-muted">
          {hint}
        </span>
      </div>
      {children}
    </li>
  );
}

/**
 * C2 · Step 2 · Items & add-ons (Basic) (2246:156). The Basic bundle, add-ons with − / +, packing
 * (switched off while `features.packing` is off) and the note for the team.
 *
 * Changes are kept here and sent as one PATCH: the add-ons and packing 0.8 s after the last click,
 * the note when the field loses focus, and everything that is left when the student leaves the step
 * (Continue, "Back to plans"). The summary card shows the estimate with the unsaved choices at once.
 */
function ItemsStep({ step }: StepProps) {
  const { config, text } = useBookingSetup();
  const { booking, update, registerFlush, setPreview, goTo } = useBookingFlow();
  const ids = useId();
  const [choices, setChoices] = useState<Choices>(() => choicesOf(booking));
  const [save, setSave] = useState<SaveState>({ kind: "idle" });
  const latest = useRef(choices);
  const dirty = useRef(new Set<Field>());
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);

  // A newer booking from the API (a save, or a reload after "booking-changed") replaces what is
  // shown, unless the student has changed something since.
  useEffect(() => {
    if (dirty.current.size > 0) return;
    const next = choicesOf(booking);
    latest.current = next;
    setChoices(next);
  }, [booking]);

  useEffect(() => {
    setPreview({ addOns: choices.addOns, packing: choices.packing });
  }, [choices.addOns, choices.packing, setPreview]);
  useEffect(() => () => setPreview(null), [setPreview]);

  const noteTooLong = choices.note.length > config.noteMaxLength;

  const flush = useCallback(async (): Promise<boolean> => {
    clearTimeout(timer.current);
    const fields = new Set(dirty.current);
    if (fields.size === 0) return true;
    const values = latest.current;
    if (values.note.length > config.noteMaxLength) return false;

    const patch: BookingPatch = {};
    if (fields.has("addOns")) patch.addOns = chosenAddOns(values.addOns);
    if (fields.has("packing")) patch.packing = values.packing;
    if (fields.has("note")) patch.customerNote = values.note;
    dirty.current.clear();
    setSave({ kind: "saving" });
    try {
      // null: the booking changed elsewhere and was loaded again; the banner of the flow says so.
      await update(patch);
      setSave({ kind: "saved" });
      return true;
    } catch (error) {
      if (canRetry(error)) {
        for (const field of fields) dirty.current.add(field);
      }
      setSave({ kind: "failed", error });
      return false;
    }
  }, [config.noteMaxLength, update]);

  useEffect(() => registerFlush(flush), [registerFlush, flush]);

  // Leaving the step another way (the browser's Back) still sends what is left.
  useEffect(
    () => () => {
      if (dirty.current.size > 0) void flush();
    },
    [flush],
  );

  // After a refused change that cannot be retried, show the booking as the API has it.
  useEffect(() => {
    if (save.kind === "failed" && !canRetry(save.error) && dirty.current.size === 0) {
      const next = choicesOf(booking);
      latest.current = next;
      setChoices(next);
    }
  }, [booking, save]);

  function change<K extends Field>(field: K, value: Choices[K], delay: number | null) {
    const next = { ...latest.current, [field]: value };
    latest.current = next;
    setChoices(next);
    dirty.current.add(field);
    clearTimeout(timer.current);
    if (delay !== null) timer.current = setTimeout(() => void flush(), delay);
  }

  const included = config.items.filter((item) => item.includedInBasic > 0);
  const addOnItems = config.items.filter((item) => item.canBeAddOn);
  const packingHintId = `${ids}-packing`;
  const noteId = `${ids}-note`;
  const noteMessage = noteTooLong ? fill(text.noteTooLong, { max: config.noteMaxLength }) : undefined;

  return (
    <>
      <StepHeading
        eyebrow={fill(text.stepOf, { step, total: 5 })}
        title={text.itemsTitle}
        lead={text.itemsLead}
      />

      {save.kind === "failed" && (
        <Banner className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
          <span>
            {text.saveFailed} {messageForError(save.error)}
          </span>
          {canRetry(save.error) && (
            <button
              type="button"
              onClick={() => void flush()}
              className="cursor-pointer font-bold underline underline-offset-2"
            >
              {text.tryAgain}
            </button>
          )}
        </Banner>
      )}

      <StepCard aria-labelledby={`${ids}-included`}>
        <div className="flex w-full items-center justify-between gap-4 pb-2">
          <h2 id={`${ids}-included`} className="text-lead leading-tight font-bold text-ink">
            {text.includedTitle}
          </h2>
          <Badge tone="success" size="sm">
            {text.includedBadge}
          </Badge>
        </div>
        <ul className="w-full">
          {included.map((item) => (
            <Row key={item.id} title={item.label} hint={item.hint}>
              <span className="flex shrink-0 items-center gap-2.5">
                <span className="text-body-md leading-tight font-bold text-navy">
                  × {item.includedInBasic}
                </span>
                <Badge tone="lavender">{text.included}</Badge>
              </span>
            </Row>
          ))}
        </ul>
      </StepCard>

      <StepCard aria-labelledby={`${ids}-add-ons`}>
        <div className="flex w-full items-start justify-between gap-4 pb-2">
          <div className="flex flex-col gap-1">
            <h2 id={`${ids}-add-ons`} className="text-lead leading-tight font-bold text-ink">
              {text.addOnsTitle}
            </h2>
            <p className="text-body-sm leading-tight text-muted">{text.addOnsLead}</p>
          </div>
          <p aria-live="polite" className="text-label text-muted">
            {save.kind === "saving" ? text.saving : save.kind === "saved" ? text.saved : ""}
          </p>
        </div>
        <ul className="w-full">
          {addOnItems.map((item) => (
            <Row
              key={item.id}
              title={item.addOnLabel}
              hint={
                item.size === "bulky"
                  ? `${formatRupees(item.unitPaise)} · ${text.bulky}`
                  : `${formatRupees(item.unitPaise)} ${text.each}`
              }
            >
              <QuantityStepper
                label={item.addOnLabel}
                value={choices.addOns[item.id] ?? 0}
                max={config.maxAddOnQuantity}
                addLabel={text.addOne}
                removeLabel={text.removeOne}
                onChange={(quantity) =>
                  change("addOns", { ...latest.current.addOns, [item.id]: quantity }, saveDelayMs)
                }
              />
            </Row>
          ))}
          <Row
            title={text.packingTitle}
            hintId={packingHintId}
            hint={
              <>
                {text.packingHint}
                {!config.packing.available && ` · ${text.comingSoon}`}
              </>
            }
          >
            <Switch
              label={text.packingTitle}
              describedBy={packingHintId}
              checked={choices.packing}
              disabled={!config.packing.available}
              onChange={(on) => change("packing", on, saveDelayMs)}
            />
          </Row>
        </ul>
      </StepCard>

      <StepCard>
        <label htmlFor={noteId} className="text-body-md leading-tight font-bold text-ink">
          {text.noteLabel}
        </label>
        <div className={cn("mt-2.5 flex w-full", fieldBoxClasses({ error: noteMessage }))}>
          <textarea
            id={noteId}
            {...fieldAria(noteId, { error: noteMessage }, `${noteId}-count`)}
            value={choices.note}
            maxLength={config.noteMaxLength}
            placeholder={text.notePlaceholder}
            onChange={(event) => change("note", event.target.value, null)}
            onBlur={() => void flush()}
            className={cn("min-h-22.5 w-full resize-y rounded-md px-4 py-3.5", fieldTextClasses)}
          />
        </div>
        <div className="flex w-full items-start justify-between gap-4">
          <FieldMessage id={noteId} error={noteMessage} />
          <p id={`${noteId}-count`} className="mt-2 text-label text-muted">
            {fill(text.noteCount, { length: choices.note.length, max: config.noteMaxLength })}
          </p>
        </div>
      </StepCard>

      <button
        type="button"
        onClick={() => void goTo(1)}
        className="cursor-pointer rounded-xs text-body-md leading-tight font-bold text-muted hover:underline"
      >
        {text.backToPlans}
      </button>
    </>
  );
}

export const itemsStep: StepDefinition = {
  step: 2,
  built: true,
  Component: ItemsStep,
};
