import { Container } from "@/components/layout/container";
import { Footer } from "@/components/layout/footer";
import { MenuSocialLinks } from "@/components/layout/menu-social-links";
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
      <FrameTitle>Visitor: no account</FrameTitle>
      <NavbarFrame>
        <Navbar socialLinks={<MenuSocialLinks />} />
      </NavbarFrame>

      <FrameTitle>Logged in: account</FrameTitle>
      <DemoNavbar socialLinks={<MenuSocialLinks />} />

      <FrameTitle>{'Dashboard: account, variant="dashboard", notificationCount={3}'}</FrameTitle>
      <DemoNavbar socialLinks={<MenuSocialLinks />} variant="dashboard" notificationCount={3} />

      <FrameTitle>{'Dashboard: account, variant="dashboard", notificationCount={12}'}</FrameTitle>
      <DemoNavbar socialLinks={<MenuSocialLinks />} variant="dashboard" notificationCount={12} />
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
