"use client";

import { createContext, useContext, useMemo, type ReactNode } from "react";
import type { BookingText } from "@/content/booking";
import type { BookingConfig } from "./config";

type BookingSetup = { config: BookingConfig; text: BookingText };

const BookingSetupContext = createContext<BookingSetup | null>(null);

/** Gives the flow its settings and text, from app/book/layout.tsx (a server component). */
export function BookingSetupProvider({
  config,
  text,
  children,
}: BookingSetup & { children: ReactNode }) {
  const value = useMemo(() => ({ config, text }), [config, text]);
  return <BookingSetupContext.Provider value={value}>{children}</BookingSetupContext.Provider>;
}

export function useBookingSetup(): BookingSetup {
  const setup = useContext(BookingSetupContext);
  if (!setup) throw new Error("useBookingSetup() needs a BookingSetupProvider (app/book/layout.tsx)");
  return setup;
}
