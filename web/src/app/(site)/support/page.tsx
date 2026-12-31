import Image from "next/image";
import { settings } from "@elite-cloak-room/config";
import { Container } from "@/components/layout/container";
import { PageHero } from "@/components/sections/page-hero";
import { Icon } from "@/components/ui/icon";
import { contact } from "@/config/site";
import {
  contactForm,
  supportContactCards,
  supportHero,
  supportInfo,
  supportMetadata,
} from "@/content/support";
import { emailLink, phoneLink, whatsappLink } from "@/lib/contact-links";
import { pageMetadata } from "@/lib/page-metadata";
import { routes } from "@/lib/routes";
import { supportHoursRows, supportHoursSummary } from "@/lib/support-hours";
import { ContactCard } from "./_parts/contact-card";
import { ContactForm, type OtherWay } from "./_parts/contact-form";
import { QuickHelpCard, SupportHoursCard, VisitCard } from "./_parts/info-cards";

export const metadata = pageMetadata({ ...supportMetadata, path: routes.support });

const links = {
  phone: phoneLink(contact.phone),
  whatsapp: whatsappLink(contact.whatsapp),
  email: emailLink(contact.email),
};

const { call, whatsapp, email, notReady } = supportContactCards;

/** The address from the settings, or the design's placeholder and the campus while it is unknown. */
function addressLines(): string[] {
  if (settings.contact.address) return settings.contact.address.split("\n");
  const campus = settings.locations.find((location) => location.status === "live");
  return [
    supportInfo.visit.addressPlaceholder,
    ...(campus ? [supportInfo.visit.near(`${campus.name}, ${campus.city}, ${campus.state}`)] : []),
  ];
}

const otherWays: OtherWay[] = [
  { label: whatsapp.title, text: contact.whatsapp.text, href: links.whatsapp },
  { label: email.title, text: contact.email.text, href: links.email },
  { label: "Phone", text: contact.phone.text, href: links.phone },
];

export default function SupportPage() {
  return (
    <>
      <PageHero
        eyebrow={supportHero.eyebrow}
        title={
          <>
            {supportHero.titleStart} <em>{supportHero.titleHighlight}</em>
          </>
        }
        lead={supportHero.lead}
      />

      <section aria-label="Ways to reach us" className="pt-12 pb-6 md:pt-16">
        <Container>
          <ul className="grid gap-6 md:grid-cols-3">
            <ContactCard
              icon={<Icon name="phone" />}
              title={call.title}
              value={contact.phone.text}
              note={supportHoursSummary(settings.support.hours)}
              action={{
                label: call.action,
                href: links.phone,
                variant: "outline",
                unavailableText: notReady,
              }}
            />
            <ContactCard
              icon={
                <Image src="/illustrations/support-whatsapp.svg" alt="" width={24} height={24} />
              }
              iconTone="green"
              title={whatsapp.title}
              value={contact.whatsapp.text}
              note={whatsapp.note}
              action={{
                label: whatsapp.action,
                href: links.whatsapp,
                variant: "whatsapp",
                unavailableText: notReady,
              }}
            />
            <ContactCard
              icon={<Icon name="mail" />}
              title={email.title}
              value={contact.email.text}
              note={email.note(settings.support.replyWithinHours)}
              action={{
                label: email.action,
                href: links.email,
                variant: "outline",
                unavailableText: notReady,
              }}
            />
          </ul>
        </Container>
      </section>

      <div className="pt-4 pb-12 md:pt-10 md:pb-24">
        <Container className="flex flex-col gap-8 lg:flex-row lg:items-start">
          <ContactForm text={contactForm} otherWays={otherWays} />
          <div className="flex w-full flex-col gap-5 lg:w-95 lg:shrink-0">
            <SupportHoursCard
              title={supportInfo.hours.title}
              rows={[
                ...supportHoursRows(settings.support.hours),
                {
                  id: "visit-days",
                  days: supportInfo.hours.extra.label,
                  times: supportInfo.hours.extra.value,
                },
              ]}
            />
            <VisitCard
              title={supportInfo.visit.title}
              lines={addressLines()}
              mapPlaceholder={supportInfo.visit.mapPlaceholder}
            />
            <QuickHelpCard
              title={supportInfo.quickHelp.title}
              links={supportInfo.quickHelp.links}
            />
          </div>
        </Container>
      </div>
    </>
  );
}
