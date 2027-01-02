import { expect, test } from "vitest";
import { addressInput, emptyAddress, validateAddress } from "./address-form";

test("a hostel needs the hostel and the room; the landmark is optional", () => {
  expect(validateAddress(emptyAddress("HOSTEL"))).toEqual({ hostel: "required", room: "required" });
  expect(validateAddress({ ...emptyAddress("HOSTEL"), hostel: "BH-4", room: "512" })).toEqual({});
});

test("a home needs house, street, city, state and a PIN code of 6 digits not starting with 0", () => {
  const home = {
    ...emptyAddress("HOME"),
    house: "12 MG Road",
    street: "Sector 5",
    city: "Phagwara",
    state: "Punjab",
    pinCode: "144411",
  };
  expect(validateAddress(home)).toEqual({});
  expect(validateAddress({ ...home, pinCode: "044411" })).toEqual({ pinCode: "invalid" });
  expect(validateAddress({ ...home, pinCode: "14441" })).toEqual({ pinCode: "invalid" });
  expect(validateAddress({ ...home, pinCode: "14441a" })).toEqual({ pinCode: "invalid" });
  expect(validateAddress({ ...emptyAddress("OTHER") })).toEqual({
    house: "required",
    street: "required",
    city: "required",
    state: "required",
    pinCode: "required",
  });
});

test("the lengths of the database, counted in characters, and no control characters", () => {
  const hostel = { ...emptyAddress("HOSTEL"), hostel: "B".repeat(80), room: "1".repeat(20) };
  expect(validateAddress(hostel)).toEqual({});
  expect(validateAddress({ ...hostel, room: "1".repeat(21) })).toEqual({ room: "too-long" });
  expect(validateAddress({ ...hostel, landmark: "x".repeat(121) })).toEqual({ landmark: "too-long" });
  expect(validateAddress({ ...hostel, hostel: "BH\u00074" })).toEqual({ hostel: "invalid" });
  // An emoji is one character, as the API counts.
  expect(validateAddress({ ...hostel, room: "🏠".repeat(20) })).toEqual({});
});

test("the body sent: trimmed, only the fields of its kind, the landmark and default only when set", () => {
  expect(
    addressInput({ ...emptyAddress("HOSTEL"), hostel: " BH-4 ", room: "512", house: "ignored" }, "lpu", false),
  ).toEqual({ kind: "HOSTEL", locationId: "lpu", hostel: "BH-4", room: "512" });
  expect(
    addressInput(
      {
        ...emptyAddress("OTHER"),
        house: "A-1",
        street: "Main Road",
        city: "Jalandhar",
        state: "Punjab",
        pinCode: "144001",
        landmark: " Near the temple ",
      },
      "lpu",
      true,
    ),
  ).toEqual({
    kind: "OTHER",
    locationId: "lpu",
    house: "A-1",
    street: "Main Road",
    city: "Jalandhar",
    state: "Punjab",
    pinCode: "144001",
    landmark: "Near the temple",
    makeDefault: true,
  });
});
