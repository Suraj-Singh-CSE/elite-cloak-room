import { expect, test } from "vitest";
import { campusName, mapMarkers, splitLocations, type Location } from "./presence";

const lpu: Location = {
  id: "lpu",
  name: "LPU Campus",
  city: "Phagwara",
  state: "Punjab",
  status: "live",
};
const delhi: Location = {
  id: "delhi",
  name: "New Delhi",
  city: "New Delhi",
  state: "Delhi",
  status: "coming-soon",
};
const jaipur: Location = { ...delhi, id: "jaipur", name: "Jaipur", status: "live" };

test("a campus is named with its state", () => {
  expect(campusName(lpu)).toBe("LPU Campus, Punjab");
});

test("locations are split by status and keep their order", () => {
  expect(splitLocations([delhi, lpu, jaipur])).toEqual({
    live: [lpu, jaipur],
    comingSoon: [delhi],
  });
  expect(splitLocations([lpu]).comingSoon).toEqual([]);
});

test("only live campuses with a position get a marker", () => {
  const markers = mapMarkers([lpu, jaipur], {
    lpu: { left: 30, top: 18 },
    delhi: { left: 1, top: 1 },
  });
  expect(markers).toEqual([{ id: "lpu", label: "LPU Campus", position: { left: 30, top: 18 } }]);
});
