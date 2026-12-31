import { ImageResponse } from "next/og";
import { businessName } from "@/config/site";
import { ogImage } from "@/lib/og-image";

/*
 * The link preview of every page: 1200 × 630, drawn when the site is built. It uses the brand
 * colours from src/styles/tokens.css and the font that comes with next/og, so nothing is loaded from
 * another website. (Satori, which draws it, cannot read the Lato files, which are WOFF2.)
 */

export const alt = ogImage.alt;
export const size = { width: ogImage.width, height: ogImage.height };
export const contentType = ogImage.type;

const colors = {
  navy: "#2c2d5b",
  coral: "#f67366",
  lavender: "#aca7e9",
  lavenderSoft: "#eeecfc",
};

export default function OpengraphImage() {
  // "Elite Cloak Room" with the middle word in coral, as in the footer.
  const [first, middle, ...rest] = businessName.split(" ");

  return new ImageResponse(
    <div
      style={{
        width: "100%",
        height: "100%",
        display: "flex",
        flexDirection: "column",
        justifyContent: "center",
        padding: "0 96px",
        backgroundColor: colors.navy,
        color: "white",
      }}
    >
      <div
        style={{
          display: "flex",
          width: 120,
          height: 12,
          borderRadius: 6,
          backgroundColor: colors.coral,
        }}
      />
      <div
        style={{ display: "flex", marginTop: 48, fontSize: 104, lineHeight: 1.1 }}
      >
        {first}
        {middle && <span style={{ marginLeft: 28, color: colors.coral }}>{middle}</span>}
        {rest.length > 0 && <span style={{ marginLeft: 28 }}>{rest.join(" ")}</span>}
      </div>
      <div style={{ display: "flex", marginTop: 36, fontSize: 44, color: colors.lavenderSoft }}>
        Student luggage pick-up, storage and drop-off
      </div>
      <div style={{ display: "flex", marginTop: 20, fontSize: 32, color: colors.lavender }}>
        Book online. We pick up, store and bring it back.
      </div>
    </div>,
    size,
  );
}
