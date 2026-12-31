"use client";

import { useEffect } from "react";
import { Container } from "@/components/layout/container";
import { Button } from "@/components/ui/button";

type ErrorPageProps = {
  error: unknown;
  retry: () => void;
};

export default function ErrorPage({ error, retry }: ErrorPageProps) {
  useEffect(() => {
    console.error(error);
  }, [error]);

  // The error itself is never shown, because its message may contain internal details.
  return (
    <Container className="py-section">
      <div role="alert">
        <h1 className="text-heading font-bold">Something went wrong</h1>
        <p className="mt-2">Please try again.</p>
      </div>
      <Button onClick={() => retry()} className="mt-6">
        Try again
      </Button>
    </Container>
  );
}
