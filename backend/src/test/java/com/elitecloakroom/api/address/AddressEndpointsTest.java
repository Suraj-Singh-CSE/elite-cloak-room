package com.elitecloakroom.api.address;

import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.booking.BookingApiTestSupport;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** Saved addresses (D15) over real HTTP. */
class AddressEndpointsTest extends BookingApiTestSupport {

    @Autowired private AddressRepository addresses;

    private Map<String, Object> homeAddress() {
        Map<String, Object> address = new LinkedHashMap<>();
        address.put("kind", "HOME");
        address.put("locationId", "lpu");
        address.put("label", "Home");
        address.put("house", "Flat 4B");
        address.put("street", "Station Road");
        address.put("city", "Patna");
        address.put("state", "Bihar");
        address.put("pinCode", "800001");
        return address;
    }

    private JsonNode create(Map<String, Object> body) throws Exception {
        return ok(call("POST", "/api/v1/addresses", body), 201);
    }

    private JsonNode list() throws Exception {
        return ok(call("GET", "/api/v1/addresses", null), 200).get("addresses");
    }

    private List<String> defaults() throws Exception {
        List<String> ids = new ArrayList<>();
        for (JsonNode address : list()) {
            if (address.get("isDefault").asBoolean()) {
                ids.add(address.get("id").asString());
            }
        }
        return ids;
    }

    @Test
    void savesListsEditsAndArchives() throws Exception {
        JsonNode hostel = create(hostelAddress());
        assertThat(hostel.get("kind").asString()).isEqualTo("HOSTEL");
        assertThat(hostel.get("hostel").asString()).isEqualTo(HOSTEL);
        assertThat(hostel.get("room").asString()).isEqualTo(ROOM);
        assertThat(hostel.get("house").isNull()).isTrue();
        // The first address is the default.
        assertThat(hostel.get("isDefault").asBoolean()).isTrue();

        // Fields of another kind are ignored.
        clock.advance(Duration.ofSeconds(1));
        Map<String, Object> home = homeAddress();
        home.put("hostel", "ignored");
        JsonNode saved = create(home);
        assertThat(saved.get("isDefault").asBoolean()).isFalse();
        assertThat(saved.get("hostel").isNull()).isTrue();
        assertThat(saved.get("pinCode").asString()).isEqualTo("800001");

        assertThat(list()).hasSize(2);
        assertThat(list().get(0).get("id")).isEqualTo(hostel.get("id"));

        Map<String, Object> edited = homeAddress();
        edited.put("kind", "OTHER");
        edited.put("street", "  Boring Road ");
        JsonNode changed =
                ok(call("PATCH", "/api/v1/addresses/" + saved.get("id").asString(), edited), 200);
        assertThat(changed.get("kind").asString()).isEqualTo("OTHER");
        assertThat(changed.get("street").asString()).isEqualTo("Boring Road");

        ok(call("DELETE", "/api/v1/addresses/" + saved.get("id").asString(), null), 204);
        assertThat(list()).hasSize(1);
        // Archived, not deleted.
        assertThat(
                        addresses
                                .findByIdAndUserId(
                                        UUID.fromString(saved.get("id").asString()),
                                        student.getId())
                                .orElseThrow()
                                .isArchived())
                .isTrue();
        assertProblem(
                call("DELETE", "/api/v1/addresses/" + saved.get("id").asString(), null), 404, null);
        assertProblem(
                call("PATCH", "/api/v1/addresses/" + saved.get("id").asString(), edited),
                404,
                null);
        assertThat(auditTypes()).contains("ADDRESS_CREATED", "ADDRESS_UPDATED", "ADDRESS_ARCHIVED");
    }

    @Test
    void theDefaultMovesInOneTransactionAndFollowsAnArchive() throws Exception {
        JsonNode first = create(hostelAddress());
        clock.advance(Duration.ofSeconds(1));
        JsonNode second = create(homeAddress());
        clock.advance(Duration.ofSeconds(1));
        Map<String, Object> third = homeAddress();
        third.put("makeDefault", true);
        JsonNode newest = create(third);
        assertThat(defaults()).containsExactly(newest.get("id").asString());

        // Only the default switch.
        ok(
                call(
                        "PATCH",
                        "/api/v1/addresses/" + second.get("id").asString(),
                        Map.of("makeDefault", true)),
                200);
        assertThat(defaults()).containsExactly(second.get("id").asString());

        // Removing the default makes the oldest remaining one the default.
        ok(call("DELETE", "/api/v1/addresses/" + second.get("id").asString(), null), 204);
        assertThat(defaults()).containsExactly(first.get("id").asString());
        ok(call("DELETE", "/api/v1/addresses/" + first.get("id").asString(), null), 204);
        assertThat(defaults()).containsExactly(newest.get("id").asString());
        ok(call("DELETE", "/api/v1/addresses/" + newest.get("id").asString(), null), 204);
        assertThat(list()).isEmpty();

        // The next one saved is the default again.
        assertThat(create(homeAddress()).get("isDefault").asBoolean()).isTrue();
    }

    @Test
    void parallelDefaultSwitchesLeaveExactlyOneDefault() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.add(create(homeAddress()).get("id").asString());
        }
        List<Integer> statuses =
                together(
                        5,
                        index ->
                                call(
                                                "PATCH",
                                                "/api/v1/addresses/" + ids.get(index),
                                                Map.of("makeDefault", true))
                                        .statusCode());
        assertThat(statuses).containsOnly(200);
        assertThat(defaults()).hasSize(1);
    }

    @Test
    void atMostTenActiveAddresses() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ids.add(create(homeAddress()).get("id").asString());
        }
        assertProblem(call("POST", "/api/v1/addresses", homeAddress()), 409, "too-many-addresses");
        ok(call("DELETE", "/api/v1/addresses/" + ids.getFirst(), null), 204);
        create(homeAddress());
    }

    @Test
    void parallelCreatesCannotPassTheLimit() throws Exception {
        for (int i = 0; i < 8; i++) {
            create(homeAddress());
        }
        List<Integer> statuses =
                together(6, index -> call("POST", "/api/v1/addresses", homeAddress()).statusCode());
        assertThat(statuses).filteredOn(status -> status == 201).hasSize(2);
        assertThat(statuses).filteredOn(status -> status == 409).hasSize(4);
        assertThat(list()).hasSize(10);
    }

    @Test
    void checksEveryFieldWithoutRepeatingIt() throws Exception {
        Map<String, Object> hostel = new LinkedHashMap<>();
        hostel.put("kind", "HOSTEL");
        hostel.put("locationId", "lpu");
        hostel.put("hostel", "BH-6\u0007");
        JsonNode problem = assertProblem(call("POST", "/api/v1/addresses", hostel), 400, "invalid");
        assertThat(problem.get("errors").toString()).contains("hostel", "room");
        assertThat(problem.toString()).doesNotContain("BH-6");

        Map<String, Object> home = homeAddress();
        home.put("pinCode", "012345");
        home.put("street", "s".repeat(161));
        home.remove("city");
        JsonNode homeProblem =
                assertProblem(call("POST", "/api/v1/addresses", home), 400, "invalid");
        assertThat(homeProblem.get("errors").toString()).contains("pinCode", "street", "city");
        assertThat(homeProblem.toString()).doesNotContain("012345");

        assertProblem(
                call("POST", "/api/v1/addresses", Map.of("kind", "CASTLE", "locationId", "lpu")),
                400,
                "invalid");
        Map<String, Object> elsewhere = homeAddress();
        elsewhere.put("locationId", "mars");
        assertProblem(call("POST", "/api/v1/addresses", elsewhere), 400, "invalid");
        assertProblem(call("POST", "/api/v1/addresses", null), 400, "invalid");
        assertThat(list()).isEmpty();
    }

    @Test
    void anotherStudentsAddressLooksLikeNoAddress() throws Exception {
        JsonNode mine = create(hostelAddress());
        String other = accessToken(otherStudent());
        String theirs = "/api/v1/addresses/" + mine.get("id").asString();
        String missing = "/api/v1/addresses/" + UUID.randomUUID();

        List<HttpResponse<String>> answers =
                List.of(
                        call("PATCH", theirs, homeAddress(), other),
                        call("PATCH", missing, homeAddress(), other),
                        call("PATCH", theirs, Map.of("makeDefault", true), other),
                        call("DELETE", theirs, null, other),
                        call("DELETE", missing, null, other));
        for (HttpResponse<String> answer : answers) {
            JsonNode problem = assertProblem(answer, 404, null);
            assertThat(problem.get("detail").asString())
                    .isEqualTo("There is nothing at this address.");
            assertThat(answer.body()).doesNotContain(HOSTEL);
        }
        assertThat(ok(call("GET", "/api/v1/addresses", null, other), 200).get("addresses"))
                .isEmpty();
        JsonNode stored = list().get(0);
        assertThat(stored.get("hostel").asString()).isEqualTo(HOSTEL);
        assertThat(stored.get("isDefault").asBoolean()).isTrue();
    }

    @Test
    void aVisitKeepsItsCopyWhenTheAddressChanges(CapturedOutput output) throws Exception {
        UUID address = saveAddress(token);
        JsonNode draft = createDraft();
        ok(patch(draft, Map.of("pickup", visit(FIRST_FREE, "morning", address))), 200);

        ok(call("PATCH", "/api/v1/addresses/" + address, homeAddress()), 200);
        ok(call("DELETE", "/api/v1/addresses/" + address, null), 204);

        JsonNode view = ok(call("GET", "/api/v1/bookings/" + id(draft), null), 200);
        assertThat(view.get("pickup").get("address").get("hostel").asString()).isEqualTo(HOSTEL);
        assertThat(output.getAll()).doesNotContain(HOSTEL, ROOM, "Station Road", "800001");
    }
}
