import { Container } from "@/components/layout/container";
import { Footer } from "@/components/layout/footer";
import { Navbar } from "@/components/layout/navbar";
import { DemoNavbar } from "./demo-navbar";
import { GroupTitle, NavbarFrame } from "./parts";

function FrameTitle({ children }: { children: string }) {
  return (
    <Container>
      <GroupTitle>{children}</GroupTitle>
    </Container>
  );
}

export function Navbars() {
  return (
    <>
      <FrameTitle>Visitor: no options</FrameTitle>
      <NavbarFrame>
        <Navbar />
      </NavbarFrame>

      <FrameTitle>Logged in: account</FrameTitle>
      <DemoNavbar />

      <FrameTitle>{'Dashboard: account, variant="dashboard", notificationCount={3}'}</FrameTitle>
      <DemoNavbar variant="dashboard" notificationCount={3} />

      <FrameTitle>{'Dashboard: account, variant="dashboard", notificationCount={12}'}</FrameTitle>
      <DemoNavbar variant="dashboard" notificationCount={12} />
    </>
  );
}

export function FooterExample() {
  return (
    <div className="mt-6">
      <Footer />
    </div>
  );
}
