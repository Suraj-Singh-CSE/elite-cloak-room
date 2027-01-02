"use client";

import { useId, useRef, useState, type FormEvent } from "react";
import { Badge } from "@/components/ui/badge";
import { Banner } from "@/components/ui/banner";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { FieldMessage, fieldAria, fieldBoxClasses, fieldTextClasses } from "@/components/ui/field";
import { Icon, type IconName } from "@/components/ui/icon";
import { Modal, ModalCloseButton } from "@/components/ui/modal";
import { messageForError } from "@/content/auth-errors";
import { isApiError } from "@/lib/api/api-error";
import {
  createAddress,
  updateAddress,
  type AddressKind,
  type SavedAddress,
} from "@/lib/api/booking-api";
import { cn } from "@/lib/cn";
import { useBookingSetup } from "../../_flow/config-context";
import { fill } from "../../_flow/fill";
import {
  addressInput,
  addressMaxLength,
  emptyAddress,
  fieldsOf,
  validateAddress,
  valuesOf,
  type AddressFieldErrors,
  type AddressFieldName,
  type AddressValues,
} from "./address-form";

const kinds: { kind: AddressKind; icon: IconName }[] = [
  { kind: "HOSTEL", icon: "home" },
  { kind: "HOME", icon: "home" },
  { kind: "OTHER", icon: "map-pin" },
];

export type AddressDialogProps = {
  open: boolean;
  /** null: a new address. */
  editing: SavedAddress | null;
  /** Whether the student has no address yet: the first one is the default anyway. */
  first: boolean;
  onClose: () => void;
  onSaved: (address: SavedAddress) => void;
};

/**
 * D15 · Add / edit address (2327:654), as a pop-up inside the booking flow (C3, C4): the kind
 * (Hostel, Home, Other), the live campus, the fields of that kind, "Set as my default address".
 * Checked in the browser as the API checks (address-form.ts), then `POST /api/v1/addresses` (or
 * `PATCH` for an edit).
 */
export function AddressDialog({ open, editing, first, onClose, onSaved }: AddressDialogProps) {
  const titleId = useId();
  const [busy, setBusy] = useState(false);
  return (
    <Modal open={open} onClose={onClose} labelledBy={titleId} busy={busy} className="max-w-140">
      <AddressForm
        key={editing?.id ?? "new"}
        titleId={titleId}
        editing={editing}
        first={first}
        busy={busy}
        setBusy={setBusy}
        onClose={onClose}
        onSaved={onSaved}
      />
    </Modal>
  );
}

function AddressForm({
  titleId,
  editing,
  first,
  busy,
  setBusy,
  onClose,
  onSaved,
}: Omit<AddressDialogProps, "open"> & {
  titleId: string;
  busy: boolean;
  setBusy: (busy: boolean) => void;
}) {
  const { config, text } = useBookingSetup();
  const ids = useId();
  const form = useRef<HTMLFormElement>(null);
  const [values, setValues] = useState<AddressValues>(() =>
    editing ? valuesOf(editing) : emptyAddress(),
  );
  const [makeDefault, setMakeDefault] = useState(first || (editing?.isDefault ?? false));
  const [errors, setErrors] = useState<AddressFieldErrors>({});
  const [failure, setFailure] = useState<unknown>(null);

  function messageFor(field: AddressFieldName): string | undefined {
    const error = errors[field];
    const name = text.addressFieldNames[field];
    if (error === "required") return fill(text.fieldRequired, { field: name });
    if (error === "too-long") return fill(text.fieldTooLong, { max: addressMaxLength[field] });
    if (error === "invalid") {
      return field === "pinCode" ? text.pinCodeInvalid : fill(text.fieldInvalid, { field: name });
    }
    return undefined;
  }

  function change(field: AddressFieldName, value: string) {
    setValues((previous) => ({ ...previous, [field]: value }));
    if (errors[field]) setErrors((previous) => ({ ...previous, [field]: undefined }));
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    const found = validateAddress(values);
    setErrors(found);
    setFailure(null);
    const firstInvalid = fieldsOf(values.kind).find((field) => found[field]);
    if (firstInvalid) {
      form.current?.querySelector<HTMLElement>(`[data-field="${firstInvalid}"]`)?.focus();
      return;
    }
    setBusy(true);
    try {
      const body = addressInput(values, config.locationId, makeDefault && !editing?.isDefault);
      const saved = editing ? await updateAddress(editing.id, body) : await createAddress(body);
      onSaved(saved);
    } catch (error) {
      const fieldErrors: AddressFieldErrors = {};
      if (isApiError(error)) {
        for (const { field } of error.fieldErrors ?? []) {
          if (fieldsOf(values.kind).includes(field as AddressFieldName)) {
            fieldErrors[field as AddressFieldName] = "invalid";
          }
        }
      }
      if (Object.keys(fieldErrors).length > 0) setErrors(fieldErrors);
      else setFailure(error);
    } finally {
      setBusy(false);
    }
  }

  const visible = fieldsOf(values.kind);
  const field = (name: AddressFieldName, label: string, options: FieldOptions = {}) =>
    visible.includes(name) && (
      <AddressField
        id={`${ids}-${name}`}
        name={name}
        label={label}
        value={values[name]}
        error={messageFor(name)}
        onChange={(value) => change(name, value)}
        {...options}
      />
    );

  return (
    <form ref={form} noValidate onSubmit={(event) => void submit(event)}>
      <div className="flex items-start justify-between gap-4 border-b border-divider pt-5.5 pr-6 pb-4.5 pl-6 sm:pl-7">
        <div className="flex flex-col gap-0.5">
          <h2 id={titleId} className="text-title leading-tight font-bold text-ink">
            {editing ? text.addressDialogEdit : text.addressDialogAdd}
          </h2>
          <p className="text-label leading-tight font-medium text-muted">{text.addressDialogLead}</p>
        </div>
        <ModalCloseButton label={text.addressClose} onClick={onClose} disabled={busy} />
      </div>

      <div className="flex flex-col gap-4.5 px-6 py-5.5 sm:px-7">
        <fieldset className="flex flex-col gap-4.5">
          <legend className="mb-4.5 text-body-sm leading-tight font-bold text-ink">
            {text.addressType}
          </legend>
          <div className="flex gap-2.5">
            {kinds.map(({ kind, icon }) => {
              const checked = values.kind === kind;
              return (
                <label
                  key={kind}
                  className={cn(
                    "flex min-w-0 flex-1 cursor-pointer items-center justify-center gap-2 rounded-md py-3 text-body-sm leading-tight font-bold has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-navy",
                    checked
                      ? "border border-navy bg-lavender-soft text-navy inset-ring-[0.5px] inset-ring-navy"
                      : "border border-line bg-white text-muted",
                  )}
                >
                  <input
                    type="radio"
                    name={`${ids}-kind`}
                    value={kind}
                    checked={checked}
                    data-autofocus={checked ? true : undefined}
                    onChange={() => {
                      setValues((previous) => ({ ...previous, kind }));
                      setErrors({});
                    }}
                    className="sr-only"
                  />
                  <Icon name={icon} size={18} />
                  {text.addressKinds[kind]}
                </label>
              );
            })}
          </div>
        </fieldset>

        <div className="flex flex-col gap-2">
          <p id={`${ids}-campus`} className="text-label leading-tight font-bold text-ink">
            {text.campusLabel}
          </p>
          <CampusBox labelledBy={`${ids}-campus`} height="h-12.5" />
        </div>

        {values.kind === "HOSTEL" ? (
          <div className="flex flex-col gap-3.5 sm:flex-row">
            {field("hostel", text.hostelLabel, {
              placeholder: text.hostelPlaceholder,
              className: "flex-1",
              autoComplete: "address-line1",
            })}
            {field("room", text.roomLabel, {
              placeholder: text.roomPlaceholder,
              className: "sm:w-37.5",
              autoComplete: "address-line2",
            })}
          </div>
        ) : (
          <>
            {field("house", text.houseLabel, { autoComplete: "address-line1" })}
            {field("street", text.streetLabel, { autoComplete: "address-line2" })}
            <div className="flex flex-col gap-3.5 sm:flex-row">
              {field("city", text.cityLabel, { className: "flex-1", autoComplete: "address-level2" })}
              {field("state", text.stateLabel, { className: "flex-1", autoComplete: "address-level1" })}
              {field("pinCode", text.pinCodeLabel, {
                className: "sm:w-37.5",
                inputMode: "numeric",
                autoComplete: "postal-code",
              })}
            </div>
          </>
        )}
        {field("landmark", text.landmarkLabel, {
          optional: true,
          placeholder: text.landmarkPlaceholder,
        })}

        <p className="flex items-start gap-2.5 rounded-md bg-page px-3.5 py-3 text-label text-muted">
          <Icon name="map-pin" size={18} className="shrink-0 text-muted" />
          {text.addressKindNote}
        </p>

        {!editing?.isDefault && (
          <Checkbox
            label={text.makeDefault}
            checked={makeDefault}
            onChange={(event) => setMakeDefault(event.target.checked)}
            className="[&_label]:font-medium [&_label]:text-ink"
          />
        )}

        {failure !== null && <Banner>{messageForError(failure)}</Banner>}
      </div>

      <div className="flex flex-col-reverse gap-3 border-t border-divider px-6 pt-4 pb-5.5 sm:flex-row sm:justify-end sm:px-7">
        <Button
          type="button"
          variant="neutral"
          size="md"
          onClick={onClose}
          disabled={busy}
          className="text-muted"
        >
          {text.addressCancel}
        </Button>
        <Button type="submit" size="md" loading={busy} loadingText={text.savingAddress}>
          {text.saveAddress}
        </Button>
      </div>
    </form>
  );
}

type FieldOptions = {
  optional?: boolean;
  placeholder?: string;
  className?: string;
  autoComplete?: string;
  inputMode?: "numeric";
};

/** A field of D15: 13px bold label, 50px box. */
function AddressField({
  id,
  name,
  label,
  value,
  error,
  onChange,
  optional,
  placeholder,
  className,
  autoComplete,
  inputMode,
}: FieldOptions & {
  id: string;
  name: AddressFieldName;
  label: string;
  value: string;
  error?: string;
  onChange: (value: string) => void;
}) {
  const { text } = useBookingSetup();
  return (
    <div className={cn("flex min-w-0 flex-col", className)}>
      <label htmlFor={id} className="mb-2 flex w-fit gap-1 text-label leading-tight font-bold text-ink">
        {label}
        {optional && <span className="font-normal text-muted">({text.optional})</span>}
      </label>
      <div className={cn("flex h-12.5 items-center", fieldBoxClasses({ error }))}>
        <input
          {...fieldAria(id, { error })}
          id={id}
          data-field={name}
          type="text"
          value={value}
          placeholder={placeholder}
          autoComplete={autoComplete}
          inputMode={inputMode}
          maxLength={addressMaxLength[name]}
          onChange={(event) => onChange(event.target.value)}
          className={cn("h-full w-full min-w-0 rounded-md px-4 font-medium", fieldTextClasses)}
        />
      </div>
      <FieldMessage id={id} error={error} />
    </div>
  );
}

/** The live campus, as in C3 and D15: its name and the "LIVE" tag. Only one campus is live. */
export function CampusBox({ labelledBy, height = "h-13" }: { labelledBy: string; height?: string }) {
  const { config, text } = useBookingSetup();
  return (
    <div
      role="group"
      aria-labelledby={labelledBy}
      className={cn(
        "flex w-full items-center gap-2.5 rounded-md border border-line bg-white px-4",
        height,
      )}
    >
      <span className="min-w-0 flex-1 truncate text-body-md leading-tight text-ink">
        {config.locationName}, {config.locationCity}
      </span>
      <Badge tone="coral-soft" size="xs">
        {text.live}
      </Badge>
    </div>
  );
}
