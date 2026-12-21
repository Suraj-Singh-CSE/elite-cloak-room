"use client";

import { useEffect } from "react";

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
    <div role="alert">
      <h1 className="text-heading font-bold">Something went wrong</h1>
      <p className="mt-2">Please try again.</p>
      <button type="button" onClick={() => retry()} className="mt-4 cursor-pointer underline">
        Try again
      </button>
    </div>
  );
}
