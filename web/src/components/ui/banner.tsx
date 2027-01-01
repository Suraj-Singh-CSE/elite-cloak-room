import type { ComponentProps, ReactNode } from "react";
import { cn } from "@/lib/cn";

type BannerTone = "error" | "info" | "success";

export type BannerProps = Omit<ComponentProps<"div">, "role" | "children"> & {
  /** Default: error. info is lavender, as in D-B5 (8). */
  tone?: BannerTone;
  children: ReactNode;
};

/*
 * The design draws error banners in #e5484d on #fdecec, which is 3.6:1. The darker error-strong
 * reaches the 4.5:1 that WCAG AA asks for 14px text, as in the message box of the support form.
 */
const toneClasses: Record<BannerTone, string> = {
  error: "bg-error-soft text-error-strong",
  info: "bg-lavender-soft text-navy",
  success: "bg-success-soft text-success-strong",
};

/**
 * A message above a form's button, such as "Too many attempts" (D-B5, 4, 7, 8 and 10). Error
 * banners are announced at once (`role="alert"`), others politely (`role="status"`). Links and
 * buttons inside take the banner's colour; make them bold.
 */
export function Banner({ tone = "error", className, children, ...props }: BannerProps) {
  return (
    <div
      {...props}
      role={tone === "error" ? "alert" : "status"}
      className={cn(
        "w-full rounded-md px-4 py-3 text-body-sm font-medium",
        toneClasses[tone],
        className,
      )}
    >
      {children}
    </div>
  );
}
