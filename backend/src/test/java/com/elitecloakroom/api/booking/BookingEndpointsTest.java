package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** Create, read, change, price and cancel a booking over real HTTP. */
class BookingEndpointsTest extends BookingApiTestSupport {

    // --- Create ----------------------------------------------------------------------------------

    @Test
    void createsADraftAtStepOneWithTheItemsOfThePlan() throws Exception {
        JsonNode draft = createDraft();

        assertThat(draft.get("status").asString()).isEqualTo("DRAFT");
        assertThat(draft.get("plan").asString()).isEqualTo("BASIC");
        assertThat(draft.get("locationId").asString()).isEqualTo("lpu");
        assertThat(draft.get("reference").asString()).matches("ECR-[0-9A-HJKMNP-TV-Z]{8}");
        assertThat(draft.get("draftStep").asInt()).isEqualTo(1);
        assertThat(draft.get("storageDays").asInt()).isEqualTo(60);
        assertThat(draft.get("items")).hasSize(5);
        assertThat(draft.get("items").get(0).get("source").asString()).isEqualTo("PLAN_INCLUDED");
        assertThat(draft.get("priceLines")).isEmpty();
        assertThat(draft.get("totalPaise").isNull()).isTrue();
        assertThat(draft.get("pickup").isNull()).isTrue();
        assertThat(draft.get("return").isNull()).isTrue();
        assertThat(auditTypes()).contains("BOOKING_CREATED");
    }

    @Test
    void groupAndCustomPlansAreNotAvailableAndBadInputIsNamed() throws Exception {
        assertProblem(
                call("POST", "/api/v1/bookings", Map.of("plan", "GROUP", "locationId", "lpu")),
                409,
                "plan-not-available");
        assertProblem(
                call("POST", "/api/v1/bookings", Map.of("plan", "CUSTOM", "locationId", "lpu")),
                409,
                "plan-not-available");
        JsonNode invalid =
                assertProblem(
                        call("POST", "/api/v1/bookings", Map.of("plan", "GOLD")), 400, "invalid");
        assertThat(invalid.get("errors").toString()).contains("plan", "locationId");
        assertThat(invalid.toString()).doesNotContain("GOLD");
        assertProblem(
                call("POST", "/api/v1/bookings", Map.of("plan", "BASIC", "locationId", "mars")),
                400,
                "invalid");
        assertProblem(call("POST", "/api/v1/bookings", null), 400, "invalid");
        assertThat(jdbc.sql("select count(*) from bookings").query(Integer.class).single())
                .isZero();
    }

    @Test
    void limitsOpenBookingsAndCanResumeTheNewestDraft() throws Exception {
        JsonNode first = createDraft();
        createDraft();
        JsonNode third = createDraft();
        assertProblem(
                call("POST", "/api/v1/bookings", Map.of("plan", "BASIC", "locationId", "lpu")),
                409,
                "too-many-drafts");

        // Asking to resume gives back the newest draft, even at the limit.
        clock.advance(Duration.ofMinutes(1));
        ok(patch(first, Map.of("draftStep", 2)), 200);
        JsonNode resumed =
                ok(
                        call(
                                "POST",
                                "/api/v1/bookings",
                                Map.of("plan", "BASIC", "locationId", "lpu", "resumeDraft", true)),
                        200);
        assertThat(id(resumed)).isEqualTo(id(first));

        // A cancelled one no longer counts.
        ok(cancel(third), 200);
        createDraft();
    }

    @Test
    void parallelCreatesCannotPassTheLimit() throws Exception {
        List<Integer> statuses =
                together(
                        8,
                        index ->
                                call(
                                                "POST",
                                                "/api/v1/bookings",
                                                Map.of("plan", "BASIC", "locationId", "lpu"))
                                        .statusCode());
        assertThat(statuses).filteredOn(status -> status == 201).hasSize(3);
        assertThat(statuses).filteredOn(status -> status == 409).hasSize(5);
    }

    // --- Read ------------------------------------------------------------------------------------

    @Test
    void listsMyBookingsTheNewestFirstInPages() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ids.addFirst(id(createDraft()));
            clock.advance(Duration.ofSeconds(1));
        }
        JsonNode firstPage = ok(call("GET", "/api/v1/bookings?limit=2", null), 200);
        assertThat(firstPage.get("bookings")).hasSize(2);
        assertThat(firstPage.get("bookings").get(0).get("id").asString()).isEqualTo(ids.get(0));
        assertThat(firstPage.get("bookings").get(1).get("id").asString()).isEqualTo(ids.get(1));
        String next = firstPage.get("nextBefore").asString();
        JsonNode secondPage = ok(call("GET", "/api/v1/bookings?limit=2&before=" + next, null), 200);
        assertThat(secondPage.get("bookings")).hasSize(1);
        assertThat(secondPage.get("bookings").get(0).get("id").asString()).isEqualTo(ids.get(2));
        assertThat(secondPage.get("nextBefore").isNull()).isTrue();

        assertProblem(call("GET", "/api/v1/bookings?limit=0", null), 400, "invalid");
        assertProblem(call("GET", "/api/v1/bookings?limit=51", null), 400, "invalid");
        assertProblem(call("GET", "/api/v1/bookings?before=nope", null), 400, "invalid");

        // Another student sees none of them, and cannot page with their ids.
        String other = accessToken(otherStudent());
        assertThat(ok(call("GET", "/api/v1/bookings", null, other), 200).get("bookings")).isEmpty();
        assertProblem(call("GET", "/api/v1/bookings?before=" + next, null, other), 400, "invalid");
    }

    // --- Ownership -------------------------------------------------------------------------------

    @Test
    void anotherStudentsBookingAnswersExactlyLikeAMissingOne() throws Exception {
        JsonNode mine = draftWithPickup(FIRST_FREE, "morning");
        String other = accessToken(otherStudent());
        String missing = "/api/v1/bookings/" + UUID.randomUUID();
        String theirs = "/api/v1/bookings/" + id(mine);
        Map<String, Object> versioned = Map.of("version", version(mine), "draftStep", 3);

        List<HttpResponse<String>> answers =
                List.of(
                        call("GET", theirs, null, other),
                        call("GET", missing, null, other),
                        call("PATCH", theirs, versioned, other),
                        call("PATCH", missing, versioned, other),
                        call("POST", theirs + "/quote", versioned, other),
                        call("POST", missing + "/quote", versioned, other),
                        call("POST", theirs + "/cancel", versioned, other),
                        call("POST", missing + "/cancel", versioned, other));
        for (HttpResponse<String> answer : answers) {
            JsonNode problem = assertProblem(answer, 404, null);
            assertThat(problem.get("detail").asString())
                    .isEqualTo("There is nothing at this address.");
            assertThat(answer.body()).doesNotContain(id(mine), HOSTEL);
        }
        Booking stored = reload(mine);
        assertThat(stored.getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(stored.getDraftStep()).isEqualTo(1);
        assertThat(stored.getVersion()).isEqualTo(version(mine));
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isZero();
    }

    @Test
    void anotherStudentsAddressCannotBeUsedForAVisit() throws Exception {
        UUID theirAddress = saveAddress(accessToken(otherStudent()));
        JsonNode draft = createDraft();

        JsonNode problem =
                assertProblem(
                        patch(draft, Map.of("pickup", visit(FIRST_FREE, "morning", theirAddress))),
                        404,
                        "address-not-found");
        JsonNode missing =
                assertProblem(
                        patch(
                                draft,
                                Map.of("pickup", visit(FIRST_FREE, "morning", UUID.randomUUID()))),
                        404,
                        "address-not-found");
        assertThat(problem.get("detail")).isEqualTo(missing.get("detail"));
        assertThat(problem.toString()).doesNotContain(HOSTEL);
        assertThat(jdbc.sql("select count(*) from visits").query(Integer.class).single()).isZero();

        // A removed address of my own cannot be used either.
        UUID mine = saveAddress(token);
        ok(call("DELETE", "/api/v1/addresses/" + mine, null), 204);
        assertProblem(
                patch(draft, Map.of("pickup", visit(FIRST_FREE, "morning", mine))),
                404,
                "address-not-found");
    }

    @Test
    void needsALogin() throws Exception {
        JsonNode draft = createDraft();
        for (String[] request :
                new String[][] {
                    {"GET", "/api/v1/bookings"},
                    {"POST", "/api/v1/bookings"},
                    {"GET", "/api/v1/bookings/" + id(draft)},
                    {"PATCH", "/api/v1/bookings/" + id(draft)},
                    {"POST", "/api/v1/bookings/" + id(draft) + "/quote"},
                    {"POST", "/api/v1/bookings/" + id(draft) + "/cancel"},
                    {"GET", "/api/v1/addresses"},
                    {"POST", "/api/v1/addresses"},
                    {"PATCH", "/api/v1/addresses/" + UUID.randomUUID()},
                    {"DELETE", "/api/v1/addresses/" + UUID.randomUUID()}
                }) {
            assertThat(call(request[0], request[1], "{}", null).statusCode())
                    .as(request[0] + " " + request[1])
                    .isEqualTo(401);
            assertThat(call(request[0], request[1], "{}", "not-a-token").statusCode())
                    .isEqualTo(401);
        }
    }

    // --- Change ----------------------------------------------------------------------------------

    @Test
    void changesADraftStepByStep() throws Exception {
        UUID address = saveAddress(token);
        JsonNode draft = createDraft();

        JsonNode items =
                ok(
                        patch(
                                draft,
                                Map.of(
                                        "addOns",
                                        Map.of("cycle", 1, "cooler", 0),
                                        "customerNote",
                                        "  " + NOTE + "  ",
                                        "whatsappUpdates",
                                        true,
                                        "draftStep",
                                        3)),
                        200);
        assertThat(items.get("addOns").toString()).isEqualTo("{\"cycle\":1}");
        assertThat(items.get("items")).hasSize(6);
        assertThat(items.get("customerNote").asString()).isEqualTo(NOTE);
        assertThat(items.get("whatsappUpdates").asBoolean()).isTrue();
        assertThat(items.get("draftStep").asInt()).isEqualTo(3);
        assertThat(version(items)).isGreaterThan(version(draft));

        JsonNode pickup =
                ok(patch(items, Map.of("pickup", visit(FIRST_FREE, "midday", address))), 200);
        JsonNode visitView = pickup.get("pickup");
        assertThat(visitView.get("date").asString()).isEqualTo("2027-01-03");
        assertThat(visitView.get("slotId").asString()).isEqualTo("midday");
        assertThat(visitView.get("start").asString()).isEqualTo("11:00");
        assertThat(visitView.get("addressId").asString()).isEqualTo(address.toString());
        assertThat(visitView.get("address").get("hostel").asString()).isEqualTo(HOSTEL);
        assertThat(pickup.get("includedUntil").asString()).isEqualTo("2027-03-03");
        // Changing only a visit still gives a new version.
        assertThat(version(pickup)).isGreaterThan(version(items));

        // A return 2 weeks after the included days: 2 extra weeks, from the calendar.
        JsonNode dated =
                ok(
                        patch(
                                pickup,
                                Map.of(
                                        "return",
                                        visit(FIRST_FREE.plusDays(59 + 10), "evening", address))),
                        200);
        assertThat(dated.get("extraWeeks").asInt()).isEqualTo(2);
        assertThat(dated.get("return").get("date").asString()).isEqualTo("2027-03-13");

        // "Decide later" removes the return and keeps the weeks bought by hand.
        JsonNode later =
                ok(
                        patch(
                                dated,
                                Map.of("return", Map.of("decideLater", true, "extraWeeks", 1))),
                        200);
        assertThat(later.get("return").isNull()).isTrue();
        assertThat(later.get("extraWeeks").asInt()).isEqualTo(1);

        // An empty note removes it.
        JsonNode noNote = ok(patch(later, Map.of("customerNote", "")), 200);
        assertThat(noNote.get("customerNote").isNull()).isTrue();

        // Nothing is held or priced while it is a draft.
        assertThat(reserved("PICKUP", FIRST_FREE, "midday")).isZero();
        assertThat(noNote.get("priceLines")).isEmpty();
        assertThat(ok(call("GET", "/api/v1/bookings/" + id(draft), null), 200).toString())
                .isEqualTo(noNote.toString());
    }

    @Test
    void numbersAndBooleansMustBeSentAsSuch() throws Exception {
        // Part 3.8: Jackson turned 1.5 into 1 and "2" into 2, so 1.5 cycles were booked as 1.
        JsonNode draft = createDraft();
        String path = "/api/v1/bookings/" + id(draft);
        long version = version(draft);
        for (String change :
                List.of(
                        "\"addOns\": {\"cycle\": 1.5}",
                        "\"addOns\": {\"cycle\": 1e1}",
                        "\"addOns\": {\"cycle\": \"2\"}",
                        "\"draftStep\": 2.0",
                        "\"return\": {\"decideLater\": true, \"extraWeeks\": \"3\"}",
                        "\"packing\": \"false\"",
                        "\"whatsappUpdates\": 1")) {
            HttpResponse<String> answer =
                    call("PATCH", path, "{\"version\": " + version + ", " + change + "}");
            assertThat(answer.statusCode()).as(change + " " + answer.body()).isEqualTo(400);
        }
        assertThat(call("PATCH", path, "{\"version\": \"" + version + "\"}").statusCode())
                .isEqualTo(400);
        assertThat(call("PATCH", path, "{\"version\": " + version + ".0}").statusCode())
                .isEqualTo(400);
        assertThat(reload(draft).getVersion()).isEqualTo(version);

        JsonNode changed = ok(patch(draft, Map.of("addOns", Map.of("cycle", 2))), 200);
        assertThat(changed.get("addOns").get("cycle").asInt()).isEqualTo(2);
    }

    @Test
    void refusesWrongChangesWithClearReasons() throws Exception {
        UUID address = saveAddress(token);
        JsonNode draft = createDraft();

        JsonNode invalid =
                assertProblem(
                        patch(
                                draft,
                                Map.of(
                                        "draftStep", 9,
                                        "customerNote", "x".repeat(501),
                                        "pickup", Map.of("date", "3 Jan", "slotId", "morning"))),
                        400,
                        "invalid");
        assertThat(invalid.get("errors").toString())
                .contains("draftStep", "customerNote", "pickup.date", "pickup.addressId");
        assertThat(invalid.toString()).doesNotContain("xxxxx", "3 Jan");

        assertProblem(
                patch(draft, Map.of("addOns", Map.of("mattress", 1))), 400, "add-on-not-available");
        assertProblem(
                patch(draft, Map.of("addOns", Map.of("piano", 1))), 400, "add-on-not-available");
        assertProblem(patch(draft, Map.of("addOns", Map.of("cycle", 21))), 400, "invalid");
        assertProblem(patch(draft, Map.of("packing", true)), 409, "packing-not-available");
        assertProblem(
                patch(draft, Map.of("pickup", visit(FIRST_FREE, "night", address))),
                400,
                "invalid");
        JsonNode past =
                assertProblem(
                        patch(
                                draft,
                                Map.of("pickup", visit(TODAY.minusDays(1), "morning", address))),
                        409,
                        "slot-past");
        assertThat(past.get("visit").asString()).isEqualTo("PICKUP");
        assertProblem(
                patch(draft, Map.of("pickup", visit(TODAY.plusDays(1), "morning", address))),
                409,
                "slot-too-soon");
        assertProblem(
                patch(draft, Map.of("pickup", visit(TODAY.plusDays(91), "morning", address))),
                409,
                "slot-outside-window");
        assertProblem(
                patch(draft, Map.of("return", visit(FIRST_FREE.plusDays(5), "morning", address))),
                409,
                "pickup-required");
        assertProblem(
                patch(draft, Map.of("return", Map.of("decideLater", true, "extraWeeks", 17))),
                400,
                "invalid");
        assertProblem(call("PATCH", "/api/v1/bookings/" + id(draft), Map.of()), 400, "invalid");

        JsonNode withPickup =
                ok(patch(draft, Map.of("pickup", visit(FIRST_FREE, "morning", address))), 200);
        JsonNode outside =
                assertProblem(
                        patch(
                                withPickup,
                                Map.of(
                                        "return",
                                        visit(FIRST_FREE.plusDays(200), "morning", address))),
                        409,
                        "slot-outside-window");
        assertThat(outside.get("visit").asString()).isEqualTo("RETURN");

        // A new pick-up date that leaves the chosen return outside its window is refused.
        JsonNode withReturn =
                ok(
                        patch(
                                withPickup,
                                Map.of(
                                        "return",
                                        visit(FIRST_FREE.plusDays(3), "morning", address))),
                        200);
        JsonNode moved =
                assertProblem(
                        patch(
                                withReturn,
                                Map.of(
                                        "pickup",
                                        visit(FIRST_FREE.plusDays(5), "morning", address))),
                        409,
                        "slot-outside-window");
        assertThat(moved.get("visit").asString()).isEqualTo("RETURN");

        // None of the refusals changed anything.
        Booking stored = reload(withReturn);
        assertThat(stored.getVersion()).isEqualTo(version(withReturn));
        assertThat(stored.getDraftStep()).isEqualTo(1);
    }

    @Test
    void aChangeNeedsTheVersionLastSeen() throws Exception {
        JsonNode draft = createDraft();
        JsonNode changed = ok(patch(draft, Map.of("draftStep", 2)), 200);

        // Another tab still has the first version.
        assertProblem(patch(draft, Map.of("draftStep", 4)), 409, "booking-changed");
        assertProblem(quote(draft), 409, "booking-changed");
        assertProblem(cancel(draft), 409, "booking-changed");
        assertProblem(
                call("PATCH", "/api/v1/bookings/" + id(draft), Map.of("draftStep", 4)),
                400,
                "invalid");
        assertProblem(
                call("POST", "/api/v1/bookings/" + id(draft) + "/quote", null), 400, "invalid");
        assertThat(reload(draft).getDraftStep()).isEqualTo(2);
        assertThat(reload(draft).getVersion()).isEqualTo(version(changed));
    }

    @Test
    void parallelChangesWithTheSameVersionChangeOnce() throws Exception {
        JsonNode draft = createDraft();
        List<Integer> statuses =
                together(6, index -> patch(draft, Map.of("draftStep", 1 + index % 5)).statusCode());
        assertThat(statuses).filteredOn(status -> status == 200).hasSize(1);
        assertThat(statuses).filteredOn(status -> status == 409).hasSize(5);
    }

    // --- Price -----------------------------------------------------------------------------------

    @Test
    void aQuotePricesOnTheServerAndHoldsThePlaces() throws Exception {
        UUID address = saveAddress(token);
        JsonNode draft = createDraft();
        JsonNode filled =
                ok(
                        patch(
                                draft,
                                Map.of(
                                        "addOns", Map.of("cycle", 1),
                                        "pickup", visit(FIRST_FREE, "morning", address),
                                        "return",
                                                visit(
                                                        FIRST_FREE.plusDays(66),
                                                        "afternoon",
                                                        address))),
                        200);
        assertThat(filled.get("extraWeeks").asInt()).isEqualTo(1);

        JsonNode priced = ok(quote(filled), 200);

        assertThat(priced.get("status").asString()).isEqualTo("AWAITING_PAYMENT");
        // ₹559 plan + ₹299 cycle + ₹149 one extra week; pick-up free.
        assertThat(priced.get("totalPaise").asLong()).isEqualTo(100_700);
        assertThat(priced.get("subtotalPaise").asLong()).isEqualTo(100_700);
        assertThat(priced.get("discountPaise").asLong()).isZero();
        List<String> kinds = new ArrayList<>();
        priced.get("priceLines").forEach(line -> kinds.add(line.get("kind").asString()));
        assertThat(kinds).containsExactly("PLAN", "ADD_ON", "VISITS", "EXTRA_WEEKS");
        assertThat(priced.get("quoteExpiresAt").asString()).isEqualTo("2027-01-01T10:30:00Z");
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);
        assertThat(reserved("RETURN", FIRST_FREE.plusDays(66), "afternoon")).isEqualTo(1);
        assertThat(auditTypes()).contains("BOOKING_QUOTED", "BOOKING_STATUS_CHANGED");

        // Pricing again keeps the places (no second reservation).
        JsonNode again = ok(quote(priced), 200);
        assertThat(again.get("totalPaise").asLong()).isEqualTo(100_700);
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);
        assertThat(reserved("RETURN", FIRST_FREE.plusDays(66), "afternoon")).isEqualTo(1);
    }

    @Test
    void aPriceSentByTheClientIsIgnored() throws Exception {
        JsonNode draft = draftWithPickup(FIRST_FREE, "morning");
        Map<String, Object> tampered = new HashMap<>();
        tampered.put("version", version(draft));
        tampered.put("draftStep", 5);
        tampered.put("totalPaise", 100);
        tampered.put("subtotalPaise", 100);
        tampered.put("discountPaise", 55_800);
        tampered.put("status", "CONFIRMED");
        tampered.put("priceLines", List.of(Map.of("kind", "PLAN", "unitPaise", 1)));
        JsonNode changed = ok(call("PATCH", "/api/v1/bookings/" + id(draft), tampered), 200);
        assertThat(changed.get("status").asString()).isEqualTo("DRAFT");

        Map<String, Object> quoteBody = new LinkedHashMap<>();
        quoteBody.put("version", version(changed));
        quoteBody.put("totalPaise", 100);
        quoteBody.put("amountPaise", 100);
        JsonNode priced =
                ok(call("POST", "/api/v1/bookings/" + id(draft) + "/quote", quoteBody), 200);
        assertThat(priced.get("totalPaise").asLong()).isEqualTo(55_900);
        assertThat(reload(draft).getTotalPaise()).isEqualTo(55_900);
    }

    @Test
    void aQuoteNeedsAPickup() throws Exception {
        JsonNode draft = createDraft();
        assertProblem(quote(draft), 409, "pickup-required");
        assertThat(reload(draft).getStatus()).isEqualTo(BookingStatus.DRAFT);
    }

    @Test
    void aFullSlotRollsTheWholeQuoteBack() throws Exception {
        JsonNode draft = draftWithPickup(FIRST_FREE, "morning");
        fill("PICKUP", FIRST_FREE, "morning", 10);

        JsonNode problem = assertProblem(quote(draft), 409, "slot-full");

        assertThat(problem.get("visit").asString()).isEqualTo("PICKUP");
        Booking stored = reload(draft);
        assertThat(stored.getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(stored.hasQuote()).isFalse();
        assertThat(stored.getTotalPaise()).isZero();
        assertThat(stored.getVersion()).isEqualTo(version(draft));
        assertThat(priceLines(draft)).isZero();
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(10);
        assertThat(auditTypes()).doesNotContain("BOOKING_QUOTED");

        // A full return rolls back the pick-up that was taken before it.
        UUID address = saveAddress(token);
        JsonNode moved =
                ok(
                        patch(
                                draft,
                                Map.of(
                                        "pickup", visit(FIRST_FREE, "midday", address),
                                        "return",
                                                visit(
                                                        FIRST_FREE.plusDays(10),
                                                        "morning",
                                                        address))),
                        200);
        fill("RETURN", FIRST_FREE.plusDays(10), "morning", 10);
        JsonNode full = assertProblem(quote(moved), 409, "slot-full");
        assertThat(full.get("visit").asString()).isEqualTo("RETURN");
        assertThat(reserved("PICKUP", FIRST_FREE, "midday")).isZero();
        assertThat(reload(draft).getStatus()).isEqualTo(BookingStatus.DRAFT);
        assertThat(priceLines(draft)).isZero();
    }

    @Test
    void twoQuotesForTheLastPlaceOneWins() throws Exception {
        JsonNode mine = draftWithPickup(FIRST_FREE, "evening");
        String otherToken = accessToken(otherStudent());
        JsonNode theirs = draftWithPickup(FIRST_FREE, "evening", otherToken);
        fill("PICKUP", FIRST_FREE, "evening", 9);

        List<Integer> statuses =
                together(
                        2,
                        index ->
                                (index == 0 ? quote(mine) : quote(theirs, otherToken))
                                        .statusCode());

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(reserved("PICKUP", FIRST_FREE, "evening")).isEqualTo(10);
        long waiting =
                jdbc.sql("select count(*) from bookings where status = 'AWAITING_PAYMENT'")
                        .query(Long.class)
                        .single();
        assertThat(waiting).isEqualTo(1);
    }

    @Test
    void aSlotTooSoonByNowIsRefusedWhenPricing() throws Exception {
        JsonNode draft = draftWithPickup(FIRST_FREE, "morning");
        // 3 January 08:00 in India: the morning slot starts within 2 hours.
        clock.set(java.time.Instant.parse("2027-01-03T02:30:00Z"));
        token = accessToken(student);
        JsonNode problem = assertProblem(quote(draft), 409, "slot-too-soon");
        assertThat(problem.get("visit").asString()).isEqualTo("PICKUP");
        assertThat(reload(draft).getStatus()).isEqualTo(BookingStatus.DRAFT);
    }

    @Test
    void aChangeAfterTheQuoteGoesBackToDraftAndReleasesThePlaces() throws Exception {
        JsonNode priced = awaitingPayment();
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);

        JsonNode changed = ok(patch(priced, Map.of("addOns", Map.of("cycle", 2))), 200);

        assertThat(changed.get("status").asString()).isEqualTo("DRAFT");
        assertThat(changed.get("priceLines")).isEmpty();
        assertThat(changed.get("totalPaise").isNull()).isTrue();
        assertThat(changed.get("quoteExpiresAt").isNull()).isTrue();
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isZero();
        assertThat(auditDetails("BOOKING_UPDATED").getLast().get("backToDraft").asBoolean())
                .isTrue();

        JsonNode repriced = ok(quote(changed), 200);
        assertThat(repriced.get("totalPaise").asLong()).isEqualTo(55_900 + 2 * 29_900);
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);
    }

    // --- Cancel ----------------------------------------------------------------------------------

    @Test
    void cancelsADraftOrAnUnpaidBookingAndReleasesItsPlaces() throws Exception {
        JsonNode priced = awaitingPayment();
        JsonNode cancelled = ok(cancel(priced), 200);
        assertThat(cancelled.get("status").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancelledAt").isNull()).isFalse();
        assertThat(cancelled.get("pickup").get("status").asString()).isEqualTo("CANCELLED");
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isZero();
        assertThat(auditTypes()).contains("BOOKING_CANCELLED");

        // Nothing more can happen to it.
        assertProblem(cancel(cancelled), 409, "booking-not-cancellable");
        assertProblem(patch(cancelled, Map.of("draftStep", 2)), 409, "booking-not-editable");
        assertProblem(quote(cancelled), 409, "booking-not-editable");

        JsonNode draft = createDraft();
        assertThat(ok(cancel(draft), 200).get("status").asString()).isEqualTo("CANCELLED");
    }

    @Test
    void aConfirmedBookingCannotBeChangedOrCancelledHere() throws Exception {
        JsonNode priced = awaitingPayment();
        Booking booking = reload(priced);
        booking.moveTo(BookingStatus.CONFIRMED, StatusActor.SYSTEM, clock.instant());
        bookings.save(booking);
        JsonNode confirmed = ok(call("GET", "/api/v1/bookings/" + id(priced), null), 200);

        assertProblem(cancel(confirmed), 409, "booking-not-cancellable");
        assertProblem(patch(confirmed, Map.of("draftStep", 2)), 409, "booking-not-editable");
        assertProblem(quote(confirmed), 409, "booking-not-editable");
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);
    }

    @Test
    void aPaymentOnItsWayBlocksChangesAndCancelling() throws Exception {
        JsonNode priced = awaitingPayment();
        jdbc.sql(
                        "insert into payments (booking_id, provider_order_id, provider_payment_id,"
                                + " amount_paise, status) values (:booking, 'order_TWay1',"
                                + " 'pay_TWay1', 55900, 'AUTHORIZED')")
                .param("booking", UUID.fromString(id(priced)))
                .update();

        assertProblem(cancel(priced), 409, "payment-in-progress");
        assertProblem(patch(priced, Map.of("draftStep", 4)), 409, "payment-in-progress");
        assertProblem(quote(priced), 409, "payment-in-progress");
        assertThat(reload(priced).getStatus()).isEqualTo(BookingStatus.AWAITING_PAYMENT);
        assertThat(reserved("PICKUP", FIRST_FREE, "morning")).isEqualTo(1);

        JsonNode view = ok(call("GET", "/api/v1/bookings/" + id(priced), null), 200);
        assertThat(view.get("payment").get("status").asString()).isEqualTo("AUTHORIZED");
        assertThat(view.toString()).doesNotContain("order_TWay1", "pay_TWay1");
    }

    // --- Limits and logs -------------------------------------------------------------------------

    @Test
    void writesAndReadsAreLimitedPerUser() throws Exception {
        JsonNode draft = createDraft();
        for (int i = 1; i < 40; i++) {
            assertThat(patch(draft, Map.of("version", -1)).statusCode()).isEqualTo(409);
        }
        JsonNode limited =
                assertProblem(patch(draft, Map.of("draftStep", 2)), 429, "too-many-attempts");
        assertThat(limited.get("retryAfter").asLong()).isPositive();
        // Addresses share the limit.
        assertProblem(call("POST", "/api/v1/addresses", hostelAddress()), 429, "too-many-attempts");

        for (int i = 0; i < 40; i++) {
            assertThat(call("GET", "/api/v1/bookings/" + id(draft), null).statusCode())
                    .isEqualTo(200);
        }
        assertProblem(call("GET", "/api/v1/bookings", null), 429, "too-many-attempts");

        // Another student is not affected.
        String other = accessToken(otherStudent());
        assertThat(call("GET", "/api/v1/bookings", null, other).statusCode()).isEqualTo(200);
    }

    @Test
    void nothingPersonalReachesTheLog(CapturedOutput output) throws Exception {
        JsonNode draft = draftWithPickup(FIRST_FREE, "morning");
        ok(patch(draft, Map.of("customerNote", NOTE)), 200);
        JsonNode current = ok(call("GET", "/api/v1/bookings/" + id(draft), null), 200);
        ok(quote(current), 200);

        assertThat(output.getAll()).doesNotContain(HOSTEL, ROOM, NOTE, student.getPhone(), token);
        String audit =
                String.join(
                        "\n",
                        jdbc.sql("select detail::text from audit_events")
                                .query(String.class)
                                .list());
        assertThat(audit).doesNotContain(HOSTEL, ROOM, NOTE, student.getPhone());
    }
}
