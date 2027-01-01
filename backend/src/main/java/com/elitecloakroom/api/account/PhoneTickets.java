package com.elitecloakroom.api.account;

import com.elitecloakroom.api.otp.OtpPurpose;
import com.elitecloakroom.api.user.PhoneNumber;
import java.time.Duration;
import java.util.Optional;

/**
 * Single-use tickets that prove that a phone was verified with an OTP a short while ago: the step
 * between "verify code" and "new password".
 *
 * <p>TODO(part 2.3): TEMPORARY. Part 2.3 (sign-up) builds the shared {@code VerifiedPhoneTickets}
 * with the same shape. When it is merged, delete this interface and {@link RedisPhoneTickets} and
 * use that component instead; do not keep two.
 */
interface PhoneTickets {

    /**
     * @return a new ticket for the client; only a hash of it is stored
     */
    String issue(PhoneNumber phone, OtpPurpose purpose);

    /**
     * The phone of a ticket, without using it up, to check a new password before the ticket is
     * spent. Empty for an unknown, used, expired or badly formed ticket, or another purpose.
     */
    Optional<PhoneNumber> peek(String ticket, OtpPurpose purpose);

    /**
     * Uses up a ticket. Of two calls with the same ticket at the same moment, exactly one gets the
     * phone. Empty as for {@link #peek}; a ticket of another purpose is not used up.
     */
    Optional<PhoneNumber> consume(String ticket, OtpPurpose purpose);

    Duration validFor();
}
