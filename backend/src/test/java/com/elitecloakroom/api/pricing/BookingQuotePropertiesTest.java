package com.elitecloakroom.api.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class BookingQuotePropertiesTest {

    private static BookingQuoteProperties bind(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values))
                .bindOrCreate("app.booking", BookingQuoteProperties.class);
    }

    @Test
    void aPriceIsValidFor30MinutesByDefault() {
        assertThat(bind(Map.of()).quoteValidFor()).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void theTimeCanBeChanged() {
        assertThat(bind(Map.of("app.booking.quote-valid-for", "10m")).quoteValidFor())
                .isEqualTo(Duration.ofMinutes(10));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT59S", "PT0S", "PT-5M", "P2D"})
    void refusesTimesOutsideAMinuteToADay(String value) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new BookingQuoteProperties(Duration.parse(value)));
    }
}
