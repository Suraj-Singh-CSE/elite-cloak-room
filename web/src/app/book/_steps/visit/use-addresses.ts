"use client";

import { useCallback, useEffect, useState } from "react";
import { isApiError, networkError, type ApiError } from "@/lib/api/api-error";
import { listAddresses, type SavedAddress } from "@/lib/api/booking-api";

export type AddressBook =
  | { status: "loading"; addresses: SavedAddress[] }
  | { status: "ready"; addresses: SavedAddress[] }
  | { status: "failed"; addresses: SavedAddress[]; error: ApiError };

/** The student's saved addresses (`GET /api/v1/addresses`), oldest first, and a way to load them again. */
export function useAddresses() {
  const [book, setBook] = useState<AddressBook>({ status: "loading", addresses: [] });
  const [generation, setGeneration] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    listAddresses(controller.signal).then(
      (addresses) => {
        if (!controller.signal.aborted) setBook({ status: "ready", addresses });
      },
      (error: unknown) => {
        if (controller.signal.aborted) return;
        setBook((previous) => ({
          status: "failed",
          addresses: previous.addresses,
          error: isApiError(error) ? error : networkError(),
        }));
      },
    );
    return () => controller.abort();
  }, [generation]);

  /** Loads the list again, such as after `address-not-found`. */
  const reload = useCallback(() => setGeneration((value) => value + 1), []);

  /** Puts a saved or changed address into the list at once, before the reload answers. */
  const put = useCallback((address: SavedAddress) => {
    setBook((previous) => {
      const others = previous.addresses
        .filter((entry) => entry.id !== address.id)
        .map((entry) => (address.isDefault ? { ...entry, isDefault: false } : entry));
      const index = previous.addresses.findIndex((entry) => entry.id === address.id);
      const addresses = [...others];
      addresses.splice(index === -1 ? addresses.length : index, 0, address);
      return { status: "ready", addresses };
    });
  }, []);

  return { ...book, reload, put };
}
