import type { Settings } from "@elite-cloak-room/config";

export type Location = Settings["locations"][number];

export type MapPosition = { left: number; top: number };

export type MapMarker = { id: string; label: string; position: MapPosition };

/** The name on a campus card and in the map legend: "LPU Campus, Punjab". */
export function campusName({ name, state }: Location): string {
  return `${name}, ${state}`;
}

/** Live campuses and the places that are coming soon, each in the order of the settings file. */
export function splitLocations(locations: readonly Location[]) {
  return {
    live: locations.filter((location) => location.status === "live"),
    comingSoon: locations.filter((location) => location.status === "coming-soon"),
  };
}

/** A marker for each live campus that has a position on the map. Others are left off the map. */
export function mapMarkers(
  live: readonly Location[],
  positions: Readonly<Record<string, MapPosition>>,
): MapMarker[] {
  return live.flatMap((location) => {
    const position = positions[location.id];
    return position ? [{ id: location.id, label: location.name, position }] : [];
  });
}
