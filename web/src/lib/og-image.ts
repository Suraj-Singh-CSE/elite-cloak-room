import { businessName } from "@/config/site";

/**
 * The link preview image, drawn by src/app/opengraph-image.tsx. `pageMetadata` names it on every
 * page, because a page's own Open Graph settings replace the image Next.js would add by itself.
 */
export const ogImage = {
  url: "/opengraph-image",
  width: 1200,
  height: 630,
  alt: `${businessName}: student luggage pick-up, storage and drop-off`,
  type: "image/png",
} as const;
