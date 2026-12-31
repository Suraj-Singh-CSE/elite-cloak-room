import { Container } from "@/components/layout/container";
import { businessName } from "@/config/site";

export default function HomePage() {
  return (
    <Container className="py-section">
      <h1 className="text-heading font-bold">{businessName}</h1>
      <p className="mt-2">Student luggage pick-up, storage and drop-off.</p>
    </Container>
  );
}
