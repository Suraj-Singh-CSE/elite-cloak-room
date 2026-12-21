import type { Metadata } from "next";
import Link from "next/link";

export const metadata: Metadata = {
  title: "Page not found",
};

export default function NotFound() {
  return (
    <>
      <h1 className="text-heading font-bold">Page not found</h1>
      <p className="mt-2">This page does not exist or has moved.</p>
      <Link href="/" className="mt-4 inline-block underline">
        Go to the home page
      </Link>
    </>
  );
}
