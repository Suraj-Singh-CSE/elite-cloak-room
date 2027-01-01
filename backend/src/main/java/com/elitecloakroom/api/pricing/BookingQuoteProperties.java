package com.elitecloakroom.api.pricing;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * From {@code app.booking} in application.yaml.
 *
 * @param quoteValidFor how long a price may be paid after it was worked out; then the booking is
 *     priced again (at most a day, at least a minute)
 */
@Validated
@ConfigurationProperties("app.booking")
public record BookingQuoteProperties(@NotNull @DefaultValue("30m") Duration quoteValidFor) {

    public BookingQuoteProperties {
        if (quoteValidFor != null
                && (quoteValidFor.compareTo(Duration.ofMinutes(1)) < 0
                        || quoteValidFor.compareTo(Duration.ofDays(1)) > 0)) {
            throw new IllegalArgumentException(
                    "app.booking.quote-valid-for must be from 1 minute to 1 day");
        }
    }
}
