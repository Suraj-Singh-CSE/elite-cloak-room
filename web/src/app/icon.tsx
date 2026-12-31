import { ImageResponse } from "next/og";

/*
 * The browser tab icon: a coral "E" on navy, the brand colours from src/styles/tokens.css. Without
 * it, browsers ask for /favicon.ico and get a 404. Replace it when the logo is designed.
 */

export const size = { width: 32, height: 32 };
export const contentType = "image/png";

export default function Icon() {
  return new ImageResponse(
    <div
      style={{
        width: "100%",
        height: "100%",
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
        borderRadius: 7,
        backgroundColor: "#2c2d5b",
        color: "#f67366",
        fontSize: 24,
      }}
    >
      E
    </div>,
    size,
  );
}
