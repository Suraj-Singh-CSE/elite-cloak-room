"use client";

import { useId } from "react";
import { Badge } from "@/components/ui/badge";
import { Banner } from "@/components/ui/banner";
import { Icon } from "@/components/ui/icon";
import { messageForError } from "@/content/auth-errors";
import type { SavedAddress } from "@/lib/api/booking-api";
import { cn } from "@/lib/cn";
import { useBookingSetup } from "../../_flow/config-context";
import { fill } from "../../_flow/fill";
import { formatShortAddress } from "../../_flow/format";
import type { AddressBook } from "./use-addresses";

/** The 22px radio mark of C4 and D15: a coral disc with a white dot when chosen, a grey ring otherwise. */
export function RadioMark({ checked, className }: { checked: boolean; className?: string }) {
  return (
    <span
      aria-hidden="true"
      className={cn(
        "size-5.5 shrink-0 rounded-full bg-white",
        checked ? "border-7 border-coral" : "border-[1.5px] border-line",
        className,
      )}
    />
  );
}

/** "Hostel · Near the main gate", the grey line under an address. */
function addressDetail(address: SavedAddress, kindLabel: string, campus: string): string {
  const place =
    address.kind === "HOSTEL"
      ? campus
      : [address.city, address.pinCode].filter(Boolean).join(" ");
  return [kindLabel, place, address.landmark].filter(Boolean).join(" · ");
}

/**
 * The saved addresses as radio cards (the option cards of C4 and D15), with "Edit" on each and
 * "Add a new address" below. Used for the pick-up address (C3) and a different drop-off address (C4).
 */
export function AddressList({
  legend,
  book,
  selectedId,
  onSelect,
  onAdd,
  onEdit,
  onRetry,
  disabled = false,
}: {
  legend: string;
  book: AddressBook;
  selectedId: string | null;
  onSelect: (address: SavedAddress) => void;
  onAdd: () => void;
  onEdit: (address: SavedAddress) => void;
  onRetry: () => void;
  disabled?: boolean;
}) {
  const { config, text } = useBookingSetup();
  const name = useId();
  const campus = `${config.locationName}, ${config.locationCity}`;

  return (
    <fieldset className="flex w-full flex-col gap-3" disabled={disabled}>
      <legend className="mb-3 text-label leading-tight font-medium text-muted">{legend}</legend>

      {book.status === "loading" && book.addresses.length === 0 && (
        <p role="status" className="text-body-sm text-muted">
          {text.addressesLoading}
        </p>
      )}
      {book.status === "failed" && (
        <Banner className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
          <span>
            {text.addressesFailed} {messageForError(book.error)}
          </span>
          <button
            type="button"
            onClick={onRetry}
            className="cursor-pointer font-bold underline underline-offset-2"
          >
            {text.tryAgain}
          </button>
        </Banner>
      )}
      {book.status === "ready" && book.addresses.length === 0 && (
        <p className="text-body-sm text-muted">{text.noAddresses}</p>
      )}

      {book.addresses.map((address) => {
        const checked = address.id === selectedId;
        const title = formatShortAddress(address);
        return (
          <div
            key={address.id}
            className={cn(
              "flex w-full items-center gap-3 rounded-lg pr-4 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-navy sm:pr-5",
              // The 2px line of a chosen card is a 1px border and a 1px inset ring, so nothing moves.
              checked
                ? "border border-navy bg-lavender-soft inset-ring inset-ring-navy"
                : "border border-line bg-white",
            )}
          >
            <label className="flex min-w-0 flex-1 cursor-pointer items-center gap-4 py-4 pl-4 sm:pl-5">
              <input
                type="radio"
                name={name}
                value={address.id}
                checked={checked}
                onChange={() => onSelect(address)}
                className="sr-only"
              />
              <RadioMark checked={checked} />
              <span className="flex min-w-0 flex-col gap-0.5 leading-tight">
                <span className="flex flex-wrap items-center gap-2 text-body leading-tight font-bold text-ink">
                  {title}
                  {address.isDefault && (
                    <Badge tone="lavender" size="xs">
                      {text.defaultAddress}
                    </Badge>
                  )}
                </span>
                <span className="text-label leading-tight text-muted">
                  {addressDetail(address, text.addressKinds[address.kind], campus)}
                </span>
              </span>
            </label>
            <button
              type="button"
              aria-label={fill(text.editAddressOf, { address: title })}
              onClick={() => onEdit(address)}
              className="shrink-0 cursor-pointer rounded-xs py-2 text-label leading-tight font-bold text-navy hover:underline"
            >
              {text.editAddress}
            </button>
          </div>
        );
      })}

      <button
        type="button"
        onClick={onAdd}
        className="flex w-fit cursor-pointer items-center gap-2 rounded-xs py-1 text-body-md leading-tight font-bold text-coral hover:underline"
      >
        <Icon name="plus-circle" size={18} />
        {text.addAddress}
      </button>
    </fieldset>
  );
}
