"use client";

import { useState } from "react";
import { Container } from "@/components/layout/container";
import { Navbar, type NavbarProps } from "@/components/layout/navbar";
import { NavbarFrame } from "./parts";

const student = { name: "Rahul Sharma", phone: "+91 98765 43210" };

/** Navbar for a logged-in student, with a Logout that only shows a message. */
export function DemoNavbar(props: Omit<NavbarProps, "account">) {
  const [clicks, setClicks] = useState(0);
  return (
    <>
      <NavbarFrame variant={props.variant}>
        <Navbar {...props} account={{ user: student, onLogout: () => setClicks(clicks + 1) }} />
      </NavbarFrame>
      <Container>
        <p role="status" className="text-body-sm font-bold text-success-strong">
          {clicks > 0 && (
            <span className="block pt-3">
              Demo only: Logout was pressed ({clicks}×). Nobody was logged out.
            </span>
          )}
        </p>
      </Container>
    </>
  );
}
