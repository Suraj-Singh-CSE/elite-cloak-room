import { contact, socialProfiles } from "@/config/site";
import { SocialLinks } from "./social-links";

/** The social media icons at the bottom of the mobile menu. */
export function MenuSocialLinks() {
  return (
    <SocialLinks
      profiles={socialProfiles}
      whatsapp={contact.whatsapp}
      size="sm"
      className="justify-center pt-3"
    />
  );
}
