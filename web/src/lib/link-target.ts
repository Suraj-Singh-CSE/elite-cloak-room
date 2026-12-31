import type { ComponentProps } from "react";
import type NextLink from "next/link";

type LinkAttributes = Pick<ComponentProps<typeof NextLink>, "href" | "target" | "rel">;

/**
 * Opens links to other websites in a new tab, and stops any page opened in a new tab from
 * reaching back to ours.
 */
export function linkTarget({ href, target, rel }: LinkAttributes) {
  const isExternal = typeof href === "string" && /^(https?:)?\/\//i.test(href);
  const finalTarget = target ?? (isExternal ? "_blank" : undefined);

  if (!isExternal && finalTarget !== "_blank") {
    return { target: finalTarget, rel };
  }
  const relValues = new Set([...(rel?.split(/\s+/) ?? []), "noopener", "noreferrer"]);
  return { target: finalTarget, rel: [...relValues].filter(Boolean).join(" ") };
}
