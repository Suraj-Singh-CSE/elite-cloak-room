"use client";

import { useCallback, useState, type CSSProperties, type ReactNode } from "react";

/** "rgb(44, 45, 91)" or "color(srgb 0.17 0.18 0.36 / 0.5)" as "#2C2D5B" or "#2C2D5B 50%". */
export function toHex(color: string): string {
  const [red = 0, green = 0, blue = 0, alpha = 1] = (color.match(/[\d.]+/g) ?? []).map(Number);
  const scale = color.startsWith("color(srgb") ? 255 : 1;
  const hex = [red, green, blue]
    .map((part) => Math.round(part * scale).toString(16).padStart(2, "0"))
    .join("");
  return `#${hex.toUpperCase()}${alpha < 1 ? ` ${Math.round(alpha * 100)}%` : ""}`;
}

/** "rgb(44, 45, 91) 0px 10px 30px 0px" as "0px 10px 30px 0px #2C2D5B". */
function shadowText(shadow: string): string {
  const color = shadow.match(/^[a-z]+\([^)]*\)/)?.[0] ?? "";
  return `${shadow.slice(color.length).trim()} ${toHex(color)}`;
}

const readers = {
  colour: (style: CSSStyleDeclaration) => toHex(style.backgroundColor),
  text: (style: CSSStyleDeclaration) => `${style.fontSize} / ${style.lineHeight}`,
  width: (style: CSSStyleDeclaration) => style.width,
  maxWidth: (style: CSSStyleDeclaration) => style.maxWidth,
  radius: (style: CSSStyleDeclaration) => style.borderTopLeftRadius,
  shadow: (style: CSSStyleDeclaration) => shadowText(style.boxShadow),
};

type MeasuredProps = {
  name: string;
  /** Which value to read. */
  show: keyof typeof readers;
  /** Classes for a box behind the sample, for example to show a see-through colour on navy. */
  behind?: string;
  className?: string;
  style?: CSSProperties;
  children?: ReactNode;
};

/**
 * A sample of a design token with its name and value. The value is read from the browser, so it
 * always matches tokens.css. Reload the page after changing a token.
 */
export function Measured({ name, show, behind, className, style, children }: MeasuredProps) {
  const [value, setValue] = useState("");
  const measure = useCallback(
    (element: HTMLDivElement | null) => {
      if (element) setValue(readers[show](getComputedStyle(element)));
    },
    [show],
  );

  return (
    <div className="min-w-0">
      <div className={behind}>
        <div ref={measure} className={className} style={style}>
          {children}
        </div>
      </div>
      <p className="mt-1.5 text-caption wrap-anywhere text-muted">
        <span className="font-bold text-ink">{name}</span> <span>{value}</span>
      </p>
    </div>
  );
}
