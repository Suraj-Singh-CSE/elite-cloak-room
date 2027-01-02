package com.elitecloakroom.api.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

class BusinessSettingsReaderTest {

    private static final ClassPathResource FILE = new ClassPathResource("settings.json");

    private static Validator validator;
    private static String original;

    @BeforeAll
    static void prepare() throws IOException {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            validator = factory.getValidator();
        }
        original = FILE.getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void readsTheSharedFile() {
        BusinessSettings settings = BusinessSettingsReader.read(FILE, validator);

        assertThat(settings.business().timeZone()).hasToString("Asia/Kolkata");
        assertThat(settings.items()).isNotEmpty();
        assertThat(settings.visits().timeSlots().getFirst().start()).isInstanceOf(LocalTime.class);
        assertThat(settings.visits().slotCapacity()).isEqualTo(10);
        assertThat(settings.unconfirmed())
                .extracting(BusinessSettings.Unconfirmed::path)
                .contains("visits.slotCapacity");
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> settings.items().clear());
    }

    @Test
    void acceptsValuesThatAreNotConfirmed() {
        String file = original.replaceFirst("\"maxPaise\": \\w+", "\"maxPaise\": null");
        assertThat(read(file).damageCover().maxPaise()).isNull();
    }

    /** Each line: the first match of a pattern, what replaces it, and what the message must say. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '\u0000',
            textBlock =
                    """
                    "standardPaise": \\d+,  |                          | itemPrices.standardPaise: Missing creator property 'standardPaise'
                    "phone": [^,]+,         |                          | contact.phone: Missing creator property 'phone'
                    "standardPaise": \\d+   | "standardPaise": -1      | itemPrices.standardPaise: must be greater than or equal to 0
                    "standardPaise": \\d+   | "standardPaise": 149.5   | itemPrices.standardPaise: Cannot coerce Floating-point
                    "standardPaise": \\d+   | "standardPaise": "14900" | itemPrices.standardPaise: Cannot coerce String
                    "standardPaise": \\d+   | "standardPaise": null    | itemPrices.standardPaise: Cannot map `null`
                    "standardPaise": \\d+   | "standardPaise": 1, "standardPaise": 2 | Duplicate
                    "standardPaise"         | "x": 1, "standardPaise"  | itemPrices.x: Unrecognized property
                    "name": "Basic"         | "name": 5                | plans.basic.name: Cannot coerce Integer
                    "name": "Basic"         | "name": ""               | plans.basic.name: size must be
                    "size": "standard"      | "size": "huge"           | items[0].size: Cannot deserialize
                    "start": "09:00"        | "start": "9 AM"          | visits.timeSlots[0].start: Cannot deserialize
                    "packing": false        | "packing": "false"       | features.packing: Cannot coerce String
                    "slotCapacity": \\d+    | "slotCapacity": 0        | visits.slotCapacity: must be greater than or equal to 1
                    "slotCapacity": \\d+    | "slotCapacity": 1001     | visits.slotCapacity: must be less than or equal to 1000
                    ,\\s+"slotCapacity": \\d+ |                        | visits.slotCapacity: Missing creator property 'slotCapacity'
                    "currency": "INR"       | "currency": "USD"        | business.currency: Cannot deserialize
                    Asia/Kolkata            | UTC                      | business: Cannot construct
                    """)
    void refusesMistakes(String pattern, String replacement, String message) {
        String file = original.replaceFirst(pattern, replacement == null ? "" : replacement);
        assertThat(file).isNotEqualTo(original);
        assertThatThrownBy(() -> read(file))
                .isInstanceOf(InvalidSettingsException.class)
                .hasMessageStartingWith("settings.json is not valid. ")
                .hasMessageContaining(message);
    }

    @Test
    void refusesFilesThatAreNotSettings() {
        for (String file : new String[] {"", "null", "[]", original + "{}"}) {
            assertThatThrownBy(() -> read(file)).isInstanceOf(InvalidSettingsException.class);
        }
        assertThatThrownBy(
                        () ->
                                BusinessSettingsReader.read(
                                        new ClassPathResource("missing.json"), validator))
                .isInstanceOf(InvalidSettingsException.class)
                .hasMessage("settings.json cannot be read.");
    }

    @Test
    void explainsTheMistakeWhenTheApiCannotStart() {
        var exception = new InvalidSettingsException("itemPrices: wrong", null);
        var analysis =
                new InvalidSettingsFailureAnalyzer().analyze(new RuntimeException(exception));
        assertThat(analysis.getDescription()).isEqualTo("itemPrices: wrong");
        assertThat(analysis.getAction()).contains("npm run check:config");
    }

    private static BusinessSettings read(String file) {
        return BusinessSettingsReader.read(
                new ByteArrayResource(file.getBytes(StandardCharsets.UTF_8)), validator);
    }
}
