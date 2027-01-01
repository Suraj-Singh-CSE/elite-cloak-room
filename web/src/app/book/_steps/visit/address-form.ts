import type { AddressInput, AddressKind, SavedAddress } from "@/lib/api/booking-api";

/*
 * The fields of D15 ("Add / edit address") and the checks of the Addresses API
 * (backend AddressService): required fields, the lengths of the database, no control characters,
 * and a 6-digit PIN code that does not start with 0. Checked here first, so the student sees the
 * problem at once; the API checks again.
 */

export type AddressFieldName =
  | "hostel"
  | "room"
  | "house"
  | "street"
  | "city"
  | "state"
  | "pinCode"
  | "landmark";

export type AddressValues = { kind: AddressKind } & Record<AddressFieldName, string>;

export type AddressFieldErrors = Partial<Record<AddressFieldName, "required" | "too-long" | "invalid">>;

/** Longest text of each field (the database's limits, as `AddressService.check`). */
export const addressMaxLength: Record<AddressFieldName, number> = {
  hostel: 80,
  room: 20,
  house: 120,
  street: 160,
  city: 80,
  state: 80,
  pinCode: 6,
  landmark: 120,
};

/** The fields that a kind asks for, in the order of the form. The landmark is always optional. */
export function fieldsOf(kind: AddressKind): AddressFieldName[] {
  return kind === "HOSTEL"
    ? ["hostel", "room", "landmark"]
    : ["house", "street", "city", "state", "pinCode", "landmark"];
}

const pinCodePattern = /^[1-9][0-9]{5}$/;
const controlCharacters = /[\u0000-\u001f\u007f-\u009f]/;

function lengthOf(value: string): number {
  return [...value].length;
}

export function emptyAddress(kind: AddressKind = "HOSTEL"): AddressValues {
  return { kind, hostel: "", room: "", house: "", street: "", city: "", state: "", pinCode: "", landmark: "" };
}

export function valuesOf(address: SavedAddress): AddressValues {
  return {
    kind: address.kind,
    hostel: address.hostel ?? "",
    room: address.room ?? "",
    house: address.house ?? "",
    street: address.street ?? "",
    city: address.city ?? "",
    state: address.state ?? "",
    pinCode: address.pinCode ?? "",
    landmark: address.landmark ?? "",
  };
}

export function validateAddress(values: AddressValues): AddressFieldErrors {
  const errors: AddressFieldErrors = {};
  for (const field of fieldsOf(values.kind)) {
    const value = values[field].trim();
    if (value === "") {
      if (field !== "landmark") errors[field] = "required";
    } else if (lengthOf(value) > addressMaxLength[field]) {
      errors[field] = "too-long";
    } else if (controlCharacters.test(value)) {
      errors[field] = "invalid";
    } else if (field === "pinCode" && !pinCodePattern.test(value)) {
      errors[field] = "invalid";
    }
  }
  return errors;
}

/** The body of `POST /api/v1/addresses` (or the PATCH that replaces every field). */
export function addressInput(
  values: AddressValues,
  locationId: string,
  makeDefault: boolean,
): AddressInput {
  const landmark = values.landmark.trim();
  const extra = { ...(landmark ? { landmark } : {}), ...(makeDefault ? { makeDefault: true } : {}) };
  if (values.kind === "HOSTEL") {
    return { kind: "HOSTEL", locationId, hostel: values.hostel.trim(), room: values.room.trim(), ...extra };
  }
  return {
    kind: values.kind,
    locationId,
    house: values.house.trim(),
    street: values.street.trim(),
    city: values.city.trim(),
    state: values.state.trim(),
    pinCode: values.pinCode.trim(),
    ...extra,
  };
}
