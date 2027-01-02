import type { ReactNode } from "react";
import Image from "next/image";
import { loginText } from "@/content/login";
import { signUpText } from "@/content/sign-up";
import { cn } from "@/lib/cn";
import { illustrations } from "@/lib/illustrations";

/** The picture of each kind of screen, and its width in Figma as the largest it gets. */
const sides = {
  "sign-up": { ...illustrations.accountSignUp, alt: signUpText.illustration, size: "max-w-177.5" },
  login: { ...illustrations.accountLogin, alt: loginText.illustration, size: "max-w-178.5" },
};

export type AccountLayoutProps = {
  /** sign-up: the sign-up screens. login: the login and forgot-password screens. */
  illustration: keyof typeof sides;
  children: ReactNode;
};

/**
 * The two halves of the sign-up and login screens (D-B1, D-B2, D-B4): the form on the left, lined
 * up with the site's content, and the grey illustration side reaching the right edge. Below 1024px
 * only the form is shown.
 *
 * The illustration is the design's own (src/lib/illustrations.ts), used with the owner's
 * confirmation. Its background is the panel's grey, so it sits in the middle of the grey side, at
 * its size in Figma from 1440px and smaller on narrower screens.
 */
export function AccountLayout({ illustration, children }: AccountLayoutProps) {
  const { alt, size, ...image } = sides[illustration];

  return (
    <div className="flex lg:min-h-175.5">
      <div className="flex w-full lg:w-1/2 lg:justify-end">
        {/* Half the site's width: at 1440px the form starts 150px from the left, as in Figma. */}
        <div className="w-full px-gutter pt-10 pb-16 lg:max-w-[calc(var(--container-site)/2)] lg:pt-14 lg:pb-18 xl:px-0">
          <div className="max-w-form">{children}</div>
        </div>
      </div>
      <div className="flex w-1/2 items-center justify-center bg-panel max-lg:hidden">
        <Image {...image} alt={alt} unoptimized className={cn("h-auto w-full", size)} />
      </div>
    </div>
  );
}
