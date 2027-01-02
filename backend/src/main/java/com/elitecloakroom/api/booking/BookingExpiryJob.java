package com.elitecloakroom.api.booking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * Runs {@link BookingExpiry} every {@code app.booking.expiry-job.every} (1 minute), with a pause
 * between the end of one run and the start of the next. Switched off with {@code
 * app.booking.expiry-job.enabled=false} (the tests do, and run it by hand). Several servers may run
 * it at once: each booking is claimed with {@code for update skip locked}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.booking.expiry-job.enabled", matchIfMissing = true)
class BookingExpiryJob implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(BookingExpiryJob.class);

    private final BookingExpiry expiry;
    private final BookingApiProperties properties;

    BookingExpiryJob(BookingExpiry expiry, BookingApiProperties properties) {
        this.expiry = expiry;
        this.properties = properties;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(this::runOnce, properties.expiryJob().every());
    }

    void runOnce() {
        try {
            expiry.run();
        } catch (RuntimeException failed) {
            // The database may be down for a moment; the next run tries again.
            log.error("The booking expiry job failed", failed);
        }
    }
}
