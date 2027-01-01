import { BookingFlowRoute } from "../_flow/flow-route";

/**
 * /book/<id>/…: the booking's id is the only thing in the address. The flow loads it from the API,
 * which answers 404 for an id that is not the student's.
 */
export default async function BookingLayout({
  children,
  params,
}: LayoutProps<"/book/[bookingId]">) {
  const { bookingId } = await params;
  return <BookingFlowRoute bookingId={bookingId}>{children}</BookingFlowRoute>;
}
