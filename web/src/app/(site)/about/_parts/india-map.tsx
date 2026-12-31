import Image from "next/image";
import type { MapMarker } from "./presence";

/*
 * The map is drawn in Figma and exported with its shadow, so the file is larger than the map
 * itself. These numbers place the map's own box (647 × 736 in the design) inside the file
 * (779 × 909), in percent of the map's box.
 */
const map = { width: 647.226, height: 735.704 };
const file = { width: 779.423, height: 908.566, left: 67.007, top: 8.617 };

const fileStyle = {
  left: `${(-file.left / map.width) * 100}%`,
  top: `${(-file.top / map.height) * 100}%`,
  width: `${(file.width / map.width) * 100}%`,
};

/** Map of India with a marker for each live campus. Decorative: the panel beside it says the same. */
export function IndiaMap({ markers }: { markers: readonly MapMarker[] }) {
  return (
    <div aria-hidden="true" className="relative aspect-[647/736] w-full">
      <Image
        src="/illustrations/about-india-map.svg"
        alt=""
        width={file.width}
        height={file.height}
        className="absolute h-auto max-w-none"
        style={fileStyle}
      />
      {markers.map(({ id, label, position }) => (
        <div
          key={id}
          className="absolute flex items-center"
          style={{ left: `${position.left}%`, top: `${position.top}%` }}
        >
          {/* The point of the label, towards the marker on the map. */}
          <span className="mt-1 -mr-2.5 size-3.5 rotate-45 bg-white" />
          <span className="flex items-center gap-2 rounded-sm bg-white py-2 pr-3 pl-2 shadow-raised">
            <span className="flex size-6.5 items-center justify-center rounded-xs bg-coral">
              <Image src="/illustrations/about-truck-fast.svg" alt="" width={16} height={16} />
            </span>
            <span className="flex flex-col gap-px leading-tight whitespace-nowrap">
              <span className="text-[9px] text-faint">{label}</span>
              <span className="text-[12px] font-bold text-ink">Live</span>
            </span>
          </span>
        </div>
      ))}
    </div>
  );
}
