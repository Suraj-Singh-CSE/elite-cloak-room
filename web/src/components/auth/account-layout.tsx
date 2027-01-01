import type { ReactNode } from "react";

export type AccountLayoutProps = {
  /** What the illustration will show, for screen readers and on its placeholder. */
  illustrationLabel: string;
  children: ReactNode;
};

/**
 * The two halves of the sign-up and login screens (D-B1, D-B2, D-B4): the form on the left, lined
 * up with the site's content, and the grey illustration side reaching the right edge. Below 1024px
 * only the form is shown.
 *
 * The illustration is a raster image in Figma whose licence is unknown, so a placeholder stands in
 * for it, as on the home page.
 */
export function AccountLayout({ illustrationLabel, children }: AccountLayoutProps) {
  return (
    <div className="flex lg:min-h-175.5">
      <div className="flex w-full lg:w-1/2 lg:justify-end">
        {/* Half the site's width: at 1440px the form starts 150px from the left, as in Figma. */}
        <div className="w-full px-gutter pt-10 pb-16 lg:max-w-[calc(var(--container-site)/2)] lg:pt-14 lg:pb-18 xl:px-0">
          <div className="max-w-form">{children}</div>
        </div>
      </div>
      <div className="flex w-1/2 items-center justify-center bg-panel px-10 max-lg:hidden">
        <div
          role="img"
          aria-label={illustrationLabel}
          className="flex aspect-square w-full max-w-105 items-center justify-center rounded-4xl border border-dashed border-lavender bg-lavender-soft p-6 text-center text-body-sm text-muted"
        >
          <span aria-hidden="true">{illustrationLabel}</span>
        </div>
      </div>
    </div>
  );
}
