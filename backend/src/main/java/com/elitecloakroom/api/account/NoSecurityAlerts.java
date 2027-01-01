package com.elitecloakroom.api.account;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sends nothing yet: notifications come in Phase 5, which replaces this class with one that sends
 * the WhatsApp message and the email. See {@link SecurityAlerts}.
 */
@Component
class NoSecurityAlerts implements SecurityAlerts {

    private static final Logger log = LoggerFactory.getLogger(NoSecurityAlerts.class);

    @Override
    public void passwordChanged(UUID userId, PasswordChange how) {
        log.debug("No alert sent for a password change: user={} how={}", userId, how);
    }
}
