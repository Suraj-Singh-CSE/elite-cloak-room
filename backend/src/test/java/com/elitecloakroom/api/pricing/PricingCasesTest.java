package com.elitecloakroom.api.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.elitecloakroom.api.booking.BookingItemSource;
import com.elitecloakroom.api.booking.BookingPlan;
import com.elitecloakroom.api.booking.PriceLineKind;
import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.settings.TestSettings;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The test vectors shared with the website (packages/config/pricing-cases.json, also run by
 * pricing-cases.test.ts against the website's estimate).
 */
class PricingCasesTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String VERSION = "c".repeat(64);

    private static JsonNode file() throws IOException {
        return MAPPER.readTree(new ClassPathResource("pricing-cases.json").getContentAsByteArray());
    }

    static Stream<Arguments> cases() throws IOException {
        List<Arguments> cases = new ArrayList<>();
        for (JsonNode c : file().get("cases")) {
            cases.add(Arguments.of(c.get("name").asString(), c));
        }
        return cases.stream();
    }

    @Test
    void theFileHasCasesOfEveryKind() throws IOException {
        JsonNode file = file();
        assertThat(file.get("cases").size()).isGreaterThanOrEqualTo(15);
        List<String> errors = new ArrayList<>();
        List<String> kinds = new ArrayList<>();
        for (JsonNode c : file.get("cases")) {
            if (c.has("expectedError")) {
                errors.add(c.get("expectedError").asString());
            } else {
                c.get("expected")
                        .get("lines")
                        .forEach(line -> kinds.add(line.get("kind").asString()));
            }
        }
        assertThat(errors).containsAll(Stream.of(PricingFailure.values()).map(Enum::name).toList());
        assertThat(kinds).containsAll(Stream.of(PriceLineKind.values()).map(Enum::name).toList());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void theServerGivesTheExpectedPrice(String name, JsonNode c) throws IOException {
        LocalDate today = LocalDate.parse(file().get("today").asString());
        BusinessSettings settings =
                c.has("override") ? TestSettings.with(c.get("override")) : TestSettings.current();
        PricingEngine engine = new PricingEngine(settings, VERSION);
        PricingInput input = input(c.get("input"));

        if (c.has("expectedError")) {
            assertThatExceptionOfType(PricingException.class)
                    .isThrownBy(() -> engine.quote(input, today))
                    .extracting(PricingException::getFailure)
                    .hasToString(c.get("expectedError").asString());
            return;
        }

        Quote quote = engine.quote(input, today);
        JsonNode expected = c.get("expected");
        List<List<Object>> expectedLines = new ArrayList<>();
        for (JsonNode line : expected.get("lines")) {
            expectedLines.add(
                    List.of(
                            line.get("kind").asString(),
                            line.get("label").asString(),
                            line.get("quantity").asInt(),
                            line.get("unitPaise").asLong(),
                            line.get("amountPaise").asLong()));
        }
        assertThat(quote.lines())
                .map(
                        line ->
                                List.<Object>of(
                                        line.kind().name(),
                                        line.label(),
                                        line.quantity(),
                                        line.unitPaise(),
                                        line.amountPaise()))
                .containsExactlyElementsOf(expectedLines);

        List<List<Object>> expectedAddOns = new ArrayList<>();
        for (JsonNode item : expected.get("addOnItems")) {
            expectedAddOns.add(
                    List.of(
                            item.get("itemId").asString(),
                            item.get("quantity").asInt(),
                            item.get("unitPricePaise").asLong()));
        }
        assertThat(quote.items())
                .filteredOn(item -> item.source() == BookingItemSource.ADD_ON)
                .map(item -> List.<Object>of(item.itemId(), item.quantity(), item.unitPricePaise()))
                .containsExactlyElementsOf(expectedAddOns);

        assertThat(quote.subtotalPaise()).isEqualTo(expected.get("subtotalPaise").asLong());
        assertThat(quote.discountPaise()).isEqualTo(expected.get("discountPaise").asLong());
        assertThat(quote.totalPaise()).isEqualTo(expected.get("totalPaise").asLong());
        assertThat(quote.storageDays()).isEqualTo(expected.get("storageDays").asInt());
        assertThat(quote.settingsVersion()).isEqualTo(VERSION);
    }

    private static PricingInput input(JsonNode input) {
        Map<String, Integer> addOns = new LinkedHashMap<>();
        input.get("addOns").properties().forEach(e -> addOns.put(e.getKey(), e.getValue().asInt()));
        return new PricingInput(
                BookingPlan.valueOf(input.get("plan").asString()),
                input.get("locationId").asString(),
                addOns,
                input.get("packing").asBoolean(),
                input.get("extraWeeks").asInt(),
                LocalDate.parse(input.get("pickupDate").asString()),
                input.get("referral").asBoolean());
    }
}
