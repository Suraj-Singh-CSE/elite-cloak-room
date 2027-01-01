package com.elitecloakroom.api.otp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.redis.RedisCommands;
import com.elitecloakroom.api.redis.RedisUnavailableException;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.secret.Pepper;
import com.elitecloakroom.api.user.PhoneNumber;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

@SpringBootTest
class VerifiedPhoneTicketsTest {

    private static final PhoneNumber PHONE = PhoneNumber.parse("9876543210");
    private static final PhoneNumber OTHER_PHONE = PhoneNumber.parse("9123456780");

    @Autowired private VerifiedPhoneTickets tickets;
    @Autowired private RedisCommands redisCommands;
    @Autowired private Pepper pepper;
    @Autowired private StringRedisTemplate redis;

    @BeforeEach
    void clean() {
        TestRedis.deleteTestKeys(redis);
    }

    @Test
    void aTicketWorksOnceForItsPhoneAndPurpose() {
        VerifiedPhoneTickets.Ticket ticket = tickets.issue(PHONE, OtpPurpose.SIGN_UP);

        assertThat(ticket.value()).matches("[A-Za-z0-9_-]{43}");
        assertThat(ticket.validFor()).isEqualTo(Duration.ofMinutes(15));
        assertThat(ticket.toString()).doesNotContain(ticket.value());
        assertThat(tickets.isValid(ticket.value(), PHONE, OtpPurpose.SIGN_UP)).isTrue();
        assertThat(tickets.isValid(ticket.value(), PHONE, OtpPurpose.SIGN_UP))
                .as("checking does not use it up")
                .isTrue();
        assertThat(tickets.isValid(ticket.value(), OTHER_PHONE, OtpPurpose.SIGN_UP)).isFalse();
        assertThat(tickets.isValid(ticket.value(), PHONE, OtpPurpose.RESET_PASSWORD)).isFalse();

        assertThat(tickets.consume(ticket.value(), PHONE, OtpPurpose.SIGN_UP)).isTrue();
        assertThat(tickets.consume(ticket.value(), PHONE, OtpPurpose.SIGN_UP)).isFalse();
        assertThat(tickets.isValid(ticket.value(), PHONE, OtpPurpose.SIGN_UP)).isFalse();
    }

    @Test
    void theWrongPhoneOrPurposeUsesTheTicketUp() {
        String first = tickets.issue(PHONE, OtpPurpose.SIGN_UP).value();
        assertThat(tickets.consume(first, OTHER_PHONE, OtpPurpose.SIGN_UP)).isFalse();
        assertThat(tickets.consume(first, PHONE, OtpPurpose.SIGN_UP)).isFalse();

        String second = tickets.issue(PHONE, OtpPurpose.SIGN_UP).value();
        assertThat(tickets.consume(second, PHONE, OtpPurpose.RESET_PASSWORD)).isFalse();
        assertThat(tickets.consume(second, PHONE, OtpPurpose.SIGN_UP)).isFalse();
    }

    @Test
    void expiresInRedis() {
        String ticket = tickets.issue(PHONE, OtpPurpose.SIGN_UP).value();
        Set<String> keys = redis.keys(TestRedis.PREFIX + "ticket:*");
        assertThat(keys).hasSize(1);
        assertThat(redis.getExpire(keys.iterator().next())).isBetween(895L, 900L);

        // What Redis does when the time is up.
        redis.delete(keys);
        assertThat(tickets.isValid(ticket, PHONE, OtpPurpose.SIGN_UP)).isFalse();
        assertThat(tickets.consume(ticket, PHONE, OtpPurpose.SIGN_UP)).isFalse();
    }

    @Test
    void anExpiredTicketNoLongerWorks() throws Exception {
        VerifiedPhoneTickets shortLived =
                new VerifiedPhoneTickets(redisCommands, pepper, Duration.ofMinutes(1));
        String ticket = shortLived.issue(PHONE, OtpPurpose.SIGN_UP).value();
        String key = redis.keys(TestRedis.PREFIX + "ticket:*").iterator().next();
        redis.expire(key, Duration.ofMillis(300));
        Thread.sleep(500);
        assertThat(shortLived.consume(ticket, PHONE, OtpPurpose.SIGN_UP)).isFalse();
    }

    @Test
    void storesNeitherTheTicketNorThePhone() {
        String ticket = tickets.issue(PHONE, OtpPurpose.SIGN_UP).value();
        String key = redis.keys(TestRedis.PREFIX + "ticket:*").iterator().next();
        String value = redis.opsForValue().get(key);

        for (String text : List.of(key, value)) {
            assertThat(text)
                    .doesNotContain(ticket)
                    .doesNotContain(PHONE.e164())
                    .doesNotContain(PHONE.e164().substring(3));
        }
    }

    @Test
    void thePhoneCanBeReadBackWithTheTicketOnly() {
        String ticket =
                tickets.issue(PHONE, OtpPurpose.RESET_PASSWORD, Duration.ofMinutes(10)).value();

        assertThat(tickets.peekPhone(ticket, OtpPurpose.RESET_PASSWORD)).contains(PHONE);
        assertThat(tickets.peekPhone(ticket, OtpPurpose.RESET_PASSWORD))
                .as("reading does not use it up")
                .contains(PHONE);
        assertThat(tickets.peekPhone(ticket, OtpPurpose.SIGN_UP)).isEmpty();
        assertThat(tickets.isValid(ticket, PHONE, OtpPurpose.RESET_PASSWORD)).isTrue();

        assertThat(tickets.consumePhone(ticket, OtpPurpose.RESET_PASSWORD)).contains(PHONE);
        assertThat(tickets.consumePhone(ticket, OtpPurpose.RESET_PASSWORD)).isEmpty();
        assertThat(tickets.peekPhone(ticket, OtpPurpose.RESET_PASSWORD)).isEmpty();
    }

    @Test
    void consumePhoneWithTheWrongPurposeUsesTheTicketUp() {
        String ticket = tickets.issue(PHONE, OtpPurpose.SIGN_UP).value();

        assertThat(tickets.consumePhone(ticket, OtpPurpose.RESET_PASSWORD)).isEmpty();
        assertThat(tickets.consume(ticket, PHONE, OtpPurpose.SIGN_UP)).isFalse();
    }

    @Test
    void aTicketCanHaveAShorterLife() {
        tickets.issue(PHONE, OtpPurpose.RESET_PASSWORD, Duration.ofMinutes(10));
        Set<String> keys = redis.keys(TestRedis.PREFIX + "ticket:*");
        assertThat(redis.getExpire(keys.iterator().next())).isBetween(595L, 600L);
        for (Duration wrong : List.of(Duration.ofSeconds(59), Duration.ofMinutes(61))) {
            assertThatThrownBy(() -> tickets.issue(PHONE, OtpPurpose.RESET_PASSWORD, wrong))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aChangedValueGivesNoPhone() {
        String ticket = tickets.issue(PHONE, OtpPurpose.RESET_PASSWORD).value();
        String key = redis.keys(TestRedis.PREFIX + "ticket:*").iterator().next();
        String value = redis.opsForValue().get(key);
        // The HMAC of another phone in front of the sealed phone.
        String other = tickets.issue(OTHER_PHONE, OtpPurpose.RESET_PASSWORD).value();
        String otherKey =
                redis.keys(TestRedis.PREFIX + "ticket:*").stream()
                        .filter(candidate -> !candidate.equals(key))
                        .findFirst()
                        .orElseThrow();
        String otherValue = redis.opsForValue().get(otherKey);
        redis.opsForValue()
                .set(
                        key,
                        otherValue.substring(0, otherValue.indexOf('.'))
                                + value.substring(value.indexOf('.')));
        assertThat(tickets.peekPhone(ticket, OtpPurpose.RESET_PASSWORD)).isEmpty();
        // A sealed phone of another ticket cannot be opened with this one.
        redis.opsForValue().set(key, otherValue);
        assertThat(tickets.peekPhone(ticket, OtpPurpose.RESET_PASSWORD)).isEmpty();
        assertThat(tickets.peekPhone(other, OtpPurpose.RESET_PASSWORD)).contains(OTHER_PHONE);
    }

    @Test
    void refusesAnythingThatIsNotATicket() {
        for (String bad :
                new String[] {null, "", "abc", "x".repeat(44), "!".repeat(43), "a".repeat(43)}) {
            assertThat(tickets.isValid(bad, PHONE, OtpPurpose.SIGN_UP)).isFalse();
            assertThat(tickets.consume(bad, PHONE, OtpPurpose.SIGN_UP)).isFalse();
        }
    }

    @Test
    void ofParallelUsesExactlyOneSucceeds() throws Exception {
        String ticket = tickets.issue(PHONE, OtpPurpose.SIGN_UP).value();
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return tickets.consume(ticket, PHONE, OtpPurpose.SIGN_UP);
                                }));
            }
            start.countDown();
            int succeeded = 0;
            for (Future<Boolean> result : results) {
                succeeded += result.get() ? 1 : 0;
            }
            assertThat(succeeded).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void refusesAShortOrLongLife() {
        for (Duration wrong : new Duration[] {Duration.ofSeconds(59), Duration.ofMinutes(61)}) {
            assertThatThrownBy(() -> new VerifiedPhoneTickets(redisCommands, pepper, wrong))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void failsClosedWhenRedisIsDown() {
        try (TestRedis.Unreachable down = TestRedis.unreachable()) {
            VerifiedPhoneTickets broken =
                    new VerifiedPhoneTickets(down.commands(), pepper, Duration.ofMinutes(15));
            assertThatThrownBy(() -> broken.issue(PHONE, OtpPurpose.SIGN_UP))
                    .isInstanceOf(RedisUnavailableException.class);
            assertThatThrownBy(() -> broken.consume("a".repeat(43), PHONE, OtpPurpose.SIGN_UP))
                    .isInstanceOf(RedisUnavailableException.class);
        }
    }
}
