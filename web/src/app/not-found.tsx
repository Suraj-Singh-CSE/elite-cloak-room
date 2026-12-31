import type { Metadata } from "next";
import { Container } from "@/components/layout/container";
import { SiteShell } from "@/components/layout/site-shell";
import { ButtonLink } from "@/components/ui/button";
import { routes } from "@/lib/routes";

export const metadata: Metadata = {
  title: "Page not found",
};

export default function NotFound() {
  return (
    // Next.js shows this page without the layout in (site), so it adds the navbar and footer itself.
    <SiteShell>
      <Container className="py-section">
        <h1 className="text-heading font-bold">Page not found</h1>
        <p className="mt-2">This page does not exist or has moved.</p>
        <ButtonLink href={routes.home} className="mt-6">
          Go to the home page
        </ButtonLink>
      </Container>
    </SiteShell>
  );
}
