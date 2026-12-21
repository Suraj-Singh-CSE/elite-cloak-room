import { SiteShell } from "@/components/layout/site-shell";

/** Layout of the public pages. The folder name does not appear in their addresses. */
export default function SiteLayout({ children }: LayoutProps<"/">) {
  return <SiteShell>{children}</SiteShell>;
}
