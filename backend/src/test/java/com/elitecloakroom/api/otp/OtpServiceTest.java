package com.elitecloakroom.api.otp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.database.TestDatabase;
import com.elitecloakroom.api.otp.OtpRequestResult.Status;
import com.elitecloakroom.api.ratelimit.RateLimiter;
import com.elitecloakroom.api.redis.RedisCommands;
import com.elitecloakroom.api.redis.RedisUnavailableException;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.secret.Pepper;
import com.elitecloakroom.api.user.PhoneNumber;
import java.net.InetAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class OtpServiceTest {

    private static final PhoneNumber PHONE = PhoneNumber.parse("9876543210");
    private static final PhoneNumber OTHER_PHONE = PhoneNumber.parse("9123456780");
    private static final InetAddress IP = address("203.0.113.7");
    private static final PhoneNumber TEST_PHONE = PhoneNumber.parse("+919000000001");

    /** Keeps the codes in memory instead of sending them, so the tests can read them. */
    static class CapturingSender implements OtpSender {
        final ConcurrentLinkedQueue<String> codes = new ConcurrentLinkedQueue<>();
        volatile RuntimeException failure;

        @Override
        public void send(PhoneNumber phone, OtpPurpose purpose, String code, Duration validFor) {
            if (failure != null) {
                throw failure;
            }
            codes.add(code);
        }

        String last() {
            String last = null;
            for (String code : codes) {
                last = code;
            }
            return last;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Sender {
        @Bean
        @Primary
        CapturingSender capturingSender() {
            return new CapturingSender();
        }
    }

    @Autowired private OtpService otp;
    @Autowired private OtpProperties properties;
    @Autowired private CapturingSender sender;
    @Autowired private RedisCommands redisCommands;
    @Autowired private RateLimiter rateLimiter;
    @Autowired private Pepper pepper;
    @Autowired private AuditLog auditLog;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JdbcClient jdbc;

    @BeforeEach
    void clean() {
        TestRedis.deleteTestKeys(redis);
        TestDatabase.deleteAllRows(jdbc);
        sender.codes.clear();
        sender.failure = null;
    }

    @Test
    void usesTheNumbersOfTheSecurityDesign() {
        assertThat(properties.validFor()).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.maxAttempts()).isEqualTo(5);
        assertThat(properties.resendCooldown()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.perPhonePerHour()).isEqualTo(5);
        assertThat(properties.perPhonePerDay()).isEqualTo(10);
        assertThat(properties.perIpPerHour()).isEqualTo(20);
        assertThat(properties.verifyPerIpPerHour()).isEqualTo(30);
        assertThat(properties.sender()).isEqualTo(OtpProperties.Sender.DISABLED);
        assertThat(properties.allowLogSender()).isFalse();
        assertThat(properties.testNumbers()).isEmpty();
    }

    @Test
    void sendsACodeThatWorksOnce() {
        OtpRequestResult sent = otp.request(PHONE, OtpPurpose.LOGIN, IP);

        assertThat(sent.status()).isEqualTo(Status.SENT);
        assertThat(sent.sent()).isTrue();
        assertThat(sent.validFor()).isEqualTo(Duration.ofMinutes(5));
        assertThat(sent.retryAfter()).isEqualTo(Duration.ofSeconds(30));
        String code = sender.last();
        assertThat(code).matches("[0-9]{6}");

        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, code, IP).verified()).isTrue();
        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, code, IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
    }

    @Test
    void theCodeExpiresInRedis() {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String key = onlyKey("otp:code:");
        Long ttl = redis.getExpire(key);
        assertThat(ttl).isBetween(295L, 300L);
    }

    @Test
    void anExpiredCodeNoLongerWorks() throws Exception {
        OtpService shortLived =
                service(settings(Duration.ofMillis(700), Duration.ofSeconds(30), 5, 10, 20));
        shortLived.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        Thread.sleep(900);

        assertThat(shortLived.verify(PHONE, OtpPurpose.LOGIN, code, IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
    }

    @Test
    void aCodeWorksOnlyForItsPhoneAndPurpose() {
        otp.request(PHONE, OtpPurpose.SIGN_UP, IP);
        String code = sender.last();

        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, code, IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        assertThat(otp.verify(OTHER_PHONE, OtpPurpose.SIGN_UP, code, IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        assertThat(otp.verify(PHONE, OtpPurpose.SIGN_UP, code, IP).verified()).isTrue();
    }

    @Test
    void fiveWrongTriesDeleteTheCode() {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        String wrong = wrongCode(code);

        for (int left = 4; left >= 1; left--) {
            OtpVerifyResult result = otp.verify(PHONE, OtpPurpose.LOGIN, wrong, IP);
            assertThat(result.status()).isEqualTo(OtpVerifyResult.Status.WRONG_CODE);
            assertThat(result.attemptsLeft()).isEqualTo(left);
        }
        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, wrong, IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        assertThat(redis.keys(TestRedis.PREFIX + "otp:code:*")).isEmpty();
        // Even the right code does not work any more.
        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, code, IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
    }

    @Test
    void theRightCodeStillWorksOnTheFifthTry() {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        for (int i = 0; i < 4; i++) {
            otp.verify(PHONE, OtpPurpose.LOGIN, wrongCode(code), IP);
        }
        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, code, IP).verified()).isTrue();
    }

    @Test
    void anythingButSixDigitsIsAWrongTry() {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        for (String bad : new String[] {"", "12345", "1234567", " " + code, "abcdef", null}) {
            otp.verify(PHONE, OtpPurpose.LOGIN, bad, IP);
        }
        // The first five used up the tries, so the code is gone.
        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, code, IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
    }

    @Test
    void parallelChecksOfTheRightCodeSucceedOnce() throws Exception {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();

        List<OtpVerifyResult> results =
                inParallel(5, () -> otp.verify(PHONE, OtpPurpose.LOGIN, code, IP));

        assertThat(results).filteredOn(OtpVerifyResult::verified).hasSize(1);
    }

    @Test
    void parallelGuessesGetNoMoreThanFiveTries() throws Exception {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        String wrong = wrongCode(code);

        List<OtpVerifyResult> results =
                inParallel(40, () -> otp.verify(PHONE, OtpPurpose.LOGIN, wrong, IP));

        // At most four can be told "wrong"; from the sixth try on, the code is deleted at once.
        assertThat(results)
                .filteredOn(result -> result.status() == OtpVerifyResult.Status.WRONG_CODE)
                .hasSizeLessThanOrEqualTo(4);
        assertThat(results).noneMatch(OtpVerifyResult::verified);
        // 30 checks per address and hour: the other 10 were refused without a try.
        assertThat(results)
                .filteredOn(result -> result.status() == OtpVerifyResult.Status.LIMITED)
                .hasSize(10);
        assertThat(redis.keys(TestRedis.PREFIX + "otp:code:*")).isEmpty();
        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, code, address("198.51.100.9")).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
    }

    @Test
    void everyParallelTryIsCounted() throws Exception {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        String wrong = wrongCode(code);

        List<OtpVerifyResult> results =
                inParallel(4, () -> otp.verify(PHONE, OtpPurpose.LOGIN, wrong, IP));

        assertThat(results)
                .allMatch(result -> result.status() == OtpVerifyResult.Status.WRONG_CODE);
        // Each answer counts the tries made so far, including those of the others.
        assertThat(results)
                .extracting(OtpVerifyResult::attemptsLeft)
                .allMatch(left -> left >= 1 && left <= 4);
        assertThat(
                        redis.opsForHash()
                                .get(
                                        TestRedis.PREFIX
                                                + "otp:code:"
                                                + slot(PHONE, OtpPurpose.LOGIN),
                                        "tries"))
                .isEqualTo("4");
        // One try is left, and it is the last.
        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, code, IP).verified()).isTrue();
    }

    @Test
    void aSecondRequestWithinTheCooldownSendsNothing() {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        OtpRequestResult again = otp.request(PHONE, OtpPurpose.LOGIN, IP);

        assertThat(again.status()).isEqualTo(Status.COOLDOWN);
        assertThat(again.retryAfter())
                .isGreaterThanOrEqualTo(Duration.ofSeconds(29))
                .isLessThanOrEqualTo(Duration.ofSeconds(30));
        assertThat(again.validFor()).isZero();
        assertThat(sender.codes).hasSize(1);
        // Another purpose has its own cooldown.
        assertThat(otp.request(PHONE, OtpPurpose.RESET_PASSWORD, IP).sent()).isTrue();
    }

    @Test
    void requestWithoutSendingAnswersTheSameButSendsNothing() {
        OtpRequestResult pretended = otp.requestWithoutSending(PHONE, OtpPurpose.SIGN_UP, IP);
        OtpRequestResult sent = otp.request(OTHER_PHONE, OtpPurpose.SIGN_UP, IP);

        assertThat(pretended).isEqualTo(sent);
        assertThat(sender.codes).hasSize(1);
        assertThat(redis.keys(TestRedis.PREFIX + "otp:code:*")).hasSize(1);
        assertThat(jdbc.sql("select type from audit_events").query(String.class).list())
                .containsExactly("OTP_SENT");

        // The cooldown and the limits count as for a real code.
        OtpRequestResult again = otp.requestWithoutSending(PHONE, OtpPurpose.SIGN_UP, IP);
        assertThat(again.status()).isEqualTo(Status.COOLDOWN);
        assertThat(again.retryAfter()).isGreaterThanOrEqualTo(Duration.ofSeconds(29));
        assertThat(again.validFor()).isZero();
        assertThat(rateLimiter.check("otp-ip-hour", "ip4:203.0.113.7", 2, Duration.ofHours(1)))
                .as("two requests of the address were counted")
                .extracting(decision -> decision.allowed())
                .isEqualTo(false);
        // A real code for the phone is left alone.
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        otp.requestWithoutSending(PHONE, OtpPurpose.LOGIN, IP);
        assertThat(otp.verify(PHONE, OtpPurpose.LOGIN, code, IP).verified()).isTrue();
    }

    @Test
    void aNewCodeReplacesTheOldOne() throws Exception {
        OtpService quick =
                service(settings(Duration.ofMinutes(5), Duration.ofMillis(100), 5, 10, 20));
        quick.request(PHONE, OtpPurpose.LOGIN, IP);
        String first = sender.last();
        Thread.sleep(200);
        String second;
        do {
            // A new code can, one time in a million, be the same as the old one.
            quick.request(PHONE, OtpPurpose.LOGIN, IP);
            second = sender.last();
            Thread.sleep(200);
        } while (second.equals(first));

        assertThat(redis.keys(TestRedis.PREFIX + "otp:code:*")).hasSize(1);
        assertThat(quick.verify(PHONE, OtpPurpose.LOGIN, first, IP).status())
                .isEqualTo(OtpVerifyResult.Status.WRONG_CODE);
        assertThat(quick.verify(PHONE, OtpPurpose.LOGIN, second, IP).verified()).isTrue();
    }

    @Test
    void limitsCodesPerPhonePerHour() throws Exception {
        OtpService quick =
                service(settings(Duration.ofMinutes(5), Duration.ofMillis(50), 3, 10, 20));
        for (int i = 0; i < 3; i++) {
            assertThat(quick.request(PHONE, OtpPurpose.values()[i], IP).sent()).isTrue();
        }
        OtpRequestResult limited = quick.request(PHONE, OtpPurpose.CHANGE_PHONE, IP);

        assertThat(limited.status()).isEqualTo(Status.LIMITED);
        assertThat(limited.retryAfter())
                .isGreaterThan(Duration.ofMinutes(59))
                .isLessThanOrEqualTo(Duration.ofHours(1));
        assertThat(sender.codes).hasSize(3);
        // A refused request leaves no cooldown behind.
        assertThat(
                        redis.hasKey(
                                TestRedis.PREFIX
                                        + "otp:cooldown:"
                                        + slot(PHONE, OtpPurpose.CHANGE_PHONE)))
                .isFalse();
        assertThat(quick.request(OTHER_PHONE, OtpPurpose.LOGIN, IP).sent()).isTrue();
    }

    @Test
    void limitsCodesPerPhonePerDay() throws Exception {
        OtpService quick =
                service(settings(Duration.ofMinutes(5), Duration.ofMillis(50), 5, 2, 20));
        assertThat(quick.request(PHONE, OtpPurpose.LOGIN, IP).sent()).isTrue();
        assertThat(quick.request(PHONE, OtpPurpose.SIGN_UP, IP).sent()).isTrue();

        OtpRequestResult limited = quick.request(PHONE, OtpPurpose.RESET_PASSWORD, IP);
        assertThat(limited.status()).isEqualTo(Status.LIMITED);
        assertThat(limited.retryAfter()).isGreaterThan(Duration.ofHours(23));
    }

    @Test
    void limitsRequestsPerAddress() {
        OtpService quick =
                service(settings(Duration.ofMinutes(5), Duration.ofSeconds(30), 5, 10, 2));
        assertThat(quick.request(PHONE, OtpPurpose.LOGIN, IP).sent()).isTrue();
        // A request in the cooldown counts too: it is a request from this address.
        assertThat(quick.request(PHONE, OtpPurpose.LOGIN, IP).status()).isEqualTo(Status.COOLDOWN);

        OtpRequestResult limited = quick.request(OTHER_PHONE, OtpPurpose.LOGIN, IP);
        assertThat(limited.status()).isEqualTo(Status.LIMITED);
        assertThat(limited.retryAfter()).isGreaterThan(Duration.ofMinutes(59));
        assertThat(quick.request(OTHER_PHONE, OtpPurpose.LOGIN, address("198.51.100.1")).sent())
                .isTrue();
    }

    @Test
    void storesNeitherTheCodeNorThePhoneInRedis() {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        otp.verify(PHONE, OtpPurpose.LOGIN, wrongCode(code), IP);

        Set<String> keys = redis.keys(TestRedis.PREFIX + "*");
        assertThat(keys).isNotEmpty();
        String slot = slot(PHONE, OtpPurpose.LOGIN);
        assertThat(keys).contains(TestRedis.PREFIX + "otp:code:" + slot);
        for (String key : keys) {
            assertThat(key).doesNotContain("9876543210", "203.0.113.7", code);
            DataType type = redis.type(key);
            List<String> values = new ArrayList<>();
            switch (type) {
                case HASH ->
                        redis.<String, String>opsForHash()
                                .entries(key)
                                .forEach(
                                        (field, value) -> {
                                            values.add(field);
                                            values.add(value);
                                        });
                case STRING -> values.add(redis.opsForValue().get(key));
                case ZSET -> values.addAll(redis.opsForZSet().range(key, 0, -1));
                default -> throw new AssertionError("Unexpected type " + type + " of " + key);
            }
            for (String value : values) {
                // Only field names, small numbers, HMACs and the random IDs of the rate limits.
                assertThat(value)
                        .matches("mac|tries|[0-9]|[A-Za-z0-9_-]{43}|[0-9a-f-]{36}")
                        .isNotEqualTo(code);
            }
        }
        Map<Object, Object> stored =
                redis.opsForHash().entries(TestRedis.PREFIX + "otp:code:" + slot);
        assertThat(stored.get("mac"))
                .isEqualTo(pepper.hmacText(Pepper.Use.OTP, "code", "LOGIN", PHONE.e164(), code));
        assertThat(stored.get("tries")).isEqualTo("1");
    }

    @Test
    void writesTheAuditLogWithoutTheCodeOrThePhone(CapturedOutput output) {
        otp.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        otp.verify(PHONE, OtpPurpose.LOGIN, wrongCode(code), IP);
        otp.verify(PHONE, OtpPurpose.LOGIN, code, IP);

        List<String> events =
                jdbc.sql(
                                "select type || ' ' || coalesce(host(ip), '') || ' ' || detail::text"
                                        + " || ' ' || coalesce(user_id::text, '-') from audit_events"
                                        + " order by id")
                        .query(String.class)
                        .list();
        assertThat(events)
                .containsExactly(
                        "OTP_SENT 203.0.113.7 {\"purpose\": \"LOGIN\"} -",
                        "OTP_FAILED 203.0.113.7 {\"reason\": \"WRONG_CODE\", \"purpose\": \"LOGIN\","
                                + " \"attemptsLeft\": 4} -");
        assertThat(String.join("\n", events)).doesNotContain(code, "9876543210", "43210");
        assertThat(withoutNumbersOfTheLog(output.getAll())).doesNotContain(code, "9876543210");
    }

    @Test
    void aFailedDeliveryLeavesNoCode() {
        sender.failure = new IllegalStateException("provider down");
        assertThatThrownBy(() -> otp.request(PHONE, OtpPurpose.LOGIN, IP))
                .isInstanceOf(OtpDeliveryException.class)
                .satisfies(
                        failure ->
                                assertThat(((OtpDeliveryException) failure).getStatusCode().value())
                                        .isEqualTo(503));
        assertThat(redis.keys(TestRedis.PREFIX + "otp:code:*")).isEmpty();
        // The audit row was written before sending; it records the attempt.
        assertThat(jdbc.sql("select type from audit_events").query(String.class).list())
                .containsExactly("OTP_SENT");
    }

    @Test
    void aFailingAuditLogStopsTheRequestBeforeAnythingIsSent() {
        AuditLog broken = Mockito.mock(AuditLog.class);
        Mockito.when(
                        broken.record(
                                Mockito.any(),
                                Mockito.any(),
                                Mockito.any(),
                                Mockito.any(),
                                Mockito.anyMap()))
                .thenThrow(new IllegalStateException("database down"));
        OtpService service =
                new OtpService(redisCommands, rateLimiter, pepper, sender, broken, properties);

        assertThatThrownBy(() -> service.request(PHONE, OtpPurpose.LOGIN, IP))
                .isInstanceOf(IllegalStateException.class);
        assertThat(sender.codes).isEmpty();
        assertThat(redis.keys(TestRedis.PREFIX + "otp:code:*")).isEmpty();
    }

    @Test
    void limitsChecksPerAddressForAllPhonesWithoutTouchingTheCode() {
        OtpService strict =
                service(settings(Duration.ofMinutes(5), Duration.ofSeconds(30), 5, 10, 20, 3));
        strict.request(PHONE, OtpPurpose.LOGIN, IP);
        String code = sender.last();
        String codeKey = TestRedis.PREFIX + "otp:code:" + slot(PHONE, OtpPurpose.LOGIN);

        // Three checks from one address, for three phones: one of them has a code.
        assertThat(strict.verify(OTHER_PHONE, OtpPurpose.LOGIN, "111111", IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        assertThat(
                        strict.verify(
                                        PhoneNumber.parse("8000000001"),
                                        OtpPurpose.LOGIN,
                                        "111111",
                                        IP)
                                .status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        assertThat(strict.verify(PHONE, OtpPurpose.LOGIN, wrongCode(code), IP).status())
                .isEqualTo(OtpVerifyResult.Status.WRONG_CODE);
        assertThat(redis.opsForHash().get(codeKey, "tries")).isEqualTo("1");

        // The fourth is refused before the code is looked at: no try, same answer for any phone.
        OtpVerifyResult limited = strict.verify(PHONE, OtpPurpose.LOGIN, code, IP);
        assertThat(limited.status()).isEqualTo(OtpVerifyResult.Status.LIMITED);
        assertThat(limited.attemptsLeft()).isZero();
        assertThat(limited.retryAfter())
                .isGreaterThan(Duration.ofMinutes(59))
                .isLessThanOrEqualTo(Duration.ofHours(1));
        assertThat(strict.verify(OTHER_PHONE, OtpPurpose.LOGIN, "111111", IP))
                .isEqualTo(
                        new OtpVerifyResult(
                                OtpVerifyResult.Status.LIMITED, 0, limited.retryAfter()));
        assertThat(redis.opsForHash().get(codeKey, "tries")).isEqualTo("1");
        assertThat(
                        jdbc.sql("select count(*) from audit_events where type = 'OTP_FAILED'")
                                .query(Long.class)
                                .single())
                .isEqualTo(3);

        // Another address may still check, and the code still works.
        assertThat(strict.verify(PHONE, OtpPurpose.LOGIN, code, address("198.51.100.1")).verified())
                .isTrue();
    }

    @Test
    void theDefaultSenderRefusesToSend() {
        OtpService disabled =
                new OtpService(
                        redisCommands,
                        rateLimiter,
                        pepper,
                        new DisabledOtpSender(),
                        auditLog,
                        properties);
        assertThatThrownBy(() -> disabled.request(PHONE, OtpPurpose.LOGIN, IP))
                .isInstanceOf(OtpDeliveryException.class);
        assertThat(redis.keys(TestRedis.PREFIX + "otp:code:*")).isEmpty();
    }

    @Test
    void requestWithoutSendingFailsLikeRequestWithoutAProvider() {
        OtpService disabled =
                new OtpService(
                        redisCommands,
                        rateLimiter,
                        pepper,
                        new DisabledOtpSender(),
                        auditLog,
                        properties);
        assertThatThrownBy(() -> disabled.requestWithoutSending(PHONE, OtpPurpose.LOGIN, IP))
                .isInstanceOf(OtpDeliveryException.class);
    }

    @Test
    void failsClosedWhenRedisIsDown() {
        try (TestRedis.Unreachable down = TestRedis.unreachable()) {
            OtpService broken =
                    new OtpService(
                            down.commands(),
                            new RateLimiter(down.commands(), pepper),
                            pepper,
                            sender,
                            auditLog,
                            properties);
            assertThatThrownBy(() -> broken.request(PHONE, OtpPurpose.LOGIN, IP))
                    .isInstanceOf(RedisUnavailableException.class);
            assertThatThrownBy(() -> broken.verify(PHONE, OtpPurpose.LOGIN, "123456", IP))
                    .isInstanceOf(RedisUnavailableException.class);
        }
        assertThat(sender.codes).isEmpty();
    }

    // ------------------------------------------------------------------------------------------
    // Test numbers (app.otp.test-numbers): the code is always 000000 and nothing is sent
    // ------------------------------------------------------------------------------------------

    @Test
    void aTestNumberAlwaysGetsTheFixedCodeForEveryPurposeAndNothingIsSent() {
        OtpService service = withTestNumber(sender, properties);
        for (OtpPurpose purpose : OtpPurpose.values()) {
            OtpRequestResult sent = service.request(TEST_PHONE, purpose, IP);
            assertThat(sent)
                    .isEqualTo(
                            new OtpRequestResult(
                                    Status.SENT, Duration.ofSeconds(30), Duration.ofMinutes(5)));
            // Stored as the usual HMAC, bound to the phone and the purpose, with the usual expiry.
            String codeKey = TestRedis.PREFIX + "otp:code:" + slot(TEST_PHONE, purpose);
            assertThat(redis.opsForHash().get(codeKey, "mac"))
                    .isEqualTo(
                            pepper.hmacText(
                                    Pepper.Use.OTP,
                                    "code",
                                    purpose.name(),
                                    TEST_PHONE.e164(),
                                    "000000"));
            assertThat(redis.getExpire(codeKey)).isBetween(295L, 300L);
        }
        assertThat(sender.codes).isEmpty();

        for (OtpPurpose purpose : OtpPurpose.values()) {
            assertThat(
                            service.verify(TEST_PHONE, purpose, OtpTestNumbers.FIXED_CODE, IP)
                                    .verified())
                    .as(purpose.name())
                    .isTrue();
            // Used once, like any code.
            assertThat(service.verify(TEST_PHONE, purpose, "000000", IP).status())
                    .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        }
        assertThat(auditRows())
                .filteredOn(row -> row.startsWith("OTP_SENT"))
                .hasSize(OtpPurpose.values().length)
                .allMatch(row -> row.contains("\"testNumber\": true"));
    }

    @Test
    void theFixedCodeWorksOnlyAfterARequest() {
        OtpService service = withTestNumber(sender, properties);
        assertThat(service.verify(TEST_PHONE, OtpPurpose.LOGIN, "000000", IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        assertThat(auditRows())
                .containsExactly(
                        "OTP_FAILED {\"reason\": \"NEW_CODE_NEEDED\", \"purpose\": \"LOGIN\","
                                + " \"testNumber\": true, \"attemptsLeft\": 0}");
    }

    @Test
    void aWrongCodeForATestNumberCountsATryAndFiveEndTheCode() {
        OtpService service = withTestNumber(sender, properties);
        service.request(TEST_PHONE, OtpPurpose.SIGN_UP, IP);
        String codeKey = TestRedis.PREFIX + "otp:code:" + slot(TEST_PHONE, OtpPurpose.SIGN_UP);

        OtpVerifyResult wrong = service.verify(TEST_PHONE, OtpPurpose.SIGN_UP, "123456", IP);
        assertThat(wrong)
                .isEqualTo(
                        new OtpVerifyResult(OtpVerifyResult.Status.WRONG_CODE, 4, Duration.ZERO));
        assertThat(redis.opsForHash().get(codeKey, "tries")).isEqualTo("1");
        for (int left = 3; left >= 1; left--) {
            assertThat(service.verify(TEST_PHONE, OtpPurpose.SIGN_UP, "12345x", IP).attemptsLeft())
                    .isEqualTo(left);
        }
        assertThat(service.verify(TEST_PHONE, OtpPurpose.SIGN_UP, "999999", IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        // After the fifth wrong try the fixed code no longer works either.
        assertThat(service.verify(TEST_PHONE, OtpPurpose.SIGN_UP, "000000", IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        assertThat(redis.hasKey(codeKey)).isFalse();
        assertThat(auditRows())
                .filteredOn(row -> row.startsWith("OTP_FAILED"))
                .hasSize(6)
                .allMatch(row -> row.contains("\"testNumber\": true"));
    }

    @Test
    void otherNumbersKeepTheirRandomCodes() {
        OtpService service = withTestNumber(sender, properties);
        String code;
        do {
            // One time in a million the random code is 000000 itself.
            sender.codes.clear();
            TestRedis.deleteTestKeys(redis);
            service.request(PHONE, OtpPurpose.LOGIN, IP);
            code = sender.last();
        } while ("000000".equals(code));

        assertThat(sender.codes).hasSize(1);
        assertThat(service.verify(PHONE, OtpPurpose.LOGIN, "000000", IP).status())
                .isEqualTo(OtpVerifyResult.Status.WRONG_CODE);
        assertThat(service.verify(PHONE, OtpPurpose.LOGIN, code, IP).verified()).isTrue();
        assertThat(String.join("\n", auditRows())).doesNotContain("testNumber");
    }

    @Test
    void theLimitsAndTheCooldownStillApplyToATestNumber() throws Exception {
        OtpService strict =
                withTestNumber(
                        sender, settings(Duration.ofMinutes(5), Duration.ofSeconds(30), 5, 10, 3));
        assertThat(strict.request(TEST_PHONE, OtpPurpose.LOGIN, IP).sent()).isTrue();
        OtpRequestResult cooldown = strict.request(TEST_PHONE, OtpPurpose.LOGIN, IP);
        assertThat(cooldown.status()).isEqualTo(Status.COOLDOWN);
        assertThat(cooldown.retryAfter()).isBetween(Duration.ofSeconds(1), Duration.ofSeconds(30));
        assertThat(strict.request(TEST_PHONE, OtpPurpose.SIGN_UP, IP).sent()).isTrue();
        // The fourth request from this address, whatever the number.
        assertThat(strict.request(TEST_PHONE, OtpPurpose.RESET_PASSWORD, IP).status())
                .isEqualTo(Status.LIMITED);

        OtpService perPhone =
                withTestNumber(
                        sender, settings(Duration.ofMinutes(5), Duration.ofMillis(50), 2, 10, 20));
        InetAddress other = address("198.51.100.9");
        TestRedis.deleteTestKeys(redis);
        assertThat(perPhone.request(TEST_PHONE, OtpPurpose.LOGIN, other).sent()).isTrue();
        assertThat(perPhone.request(TEST_PHONE, OtpPurpose.SIGN_UP, other).sent()).isTrue();
        assertThat(perPhone.request(TEST_PHONE, OtpPurpose.CHANGE_PHONE, other).status())
                .isEqualTo(Status.LIMITED);

        OtpService checks =
                withTestNumber(
                        sender,
                        settings(Duration.ofMinutes(5), Duration.ofSeconds(30), 5, 10, 20, 1));
        TestRedis.deleteTestKeys(redis);
        checks.request(TEST_PHONE, OtpPurpose.LOGIN, IP);
        assertThat(checks.verify(TEST_PHONE, OtpPurpose.LOGIN, "111111", IP).status())
                .isEqualTo(OtpVerifyResult.Status.WRONG_CODE);
        // Refused before the code is read: even the fixed code is not checked.
        assertThat(checks.verify(TEST_PHONE, OtpPurpose.LOGIN, "000000", IP).status())
                .isEqualTo(OtpVerifyResult.Status.LIMITED);
        assertThat(sender.codes).isEmpty();
    }

    @Test
    void theFixedCodeExpiresLikeAnyCode() throws Exception {
        OtpService shortLived =
                withTestNumber(
                        sender,
                        settings(Duration.ofMillis(700), Duration.ofSeconds(30), 5, 10, 20));
        shortLived.request(TEST_PHONE, OtpPurpose.LOGIN, IP);
        Thread.sleep(1_000);
        assertThat(shortLived.verify(TEST_PHONE, OtpPurpose.LOGIN, "000000", IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
    }

    @Test
    void aTestNumberWritesNoCodeToTheLog(CapturedOutput output) {
        OtpService logging = withTestNumber(new LoggingOtpSender(), properties);
        logging.request(TEST_PHONE, OtpPurpose.SIGN_UP, IP);
        assertThat(output.getAll()).doesNotContain("Development OTP");
        // Another number still gets its code in the log.
        logging.request(PHONE, OtpPurpose.SIGN_UP, IP);
        assertThat(output.getAll()).contains("Development OTP for +91********10 (SIGN_UP)");
    }

    @Test
    void aTestNumberNeedsNoProviderAndAnswersTheSameWithoutSending() {
        OtpService disabled = withTestNumber(new DisabledOtpSender(), properties);
        assertThat(disabled.request(TEST_PHONE, OtpPurpose.LOGIN, IP).sent()).isTrue();
        assertThat(disabled.verify(TEST_PHONE, OtpPurpose.LOGIN, "000000", IP).verified()).isTrue();
        assertThat(disabled.requestWithoutSending(TEST_PHONE, OtpPurpose.SIGN_UP, IP))
                .isEqualTo(
                        new OtpRequestResult(
                                Status.SENT, Duration.ofSeconds(30), Duration.ofMinutes(5)));
        // requestWithoutSending stores no code, for a test number as for any number.
        assertThat(disabled.verify(TEST_PHONE, OtpPurpose.SIGN_UP, "000000", IP).status())
                .isEqualTo(OtpVerifyResult.Status.NEW_CODE_NEEDED);
        // Other numbers still fail with 503 while no provider is set up.
        assertThatThrownBy(() -> disabled.request(PHONE, OtpPurpose.LOGIN, IP))
                .isInstanceOf(OtpDeliveryException.class);
        assertThatThrownBy(() -> disabled.requestWithoutSending(PHONE, OtpPurpose.SIGN_UP, IP))
                .isInstanceOf(OtpDeliveryException.class);
    }

    @Test
    void refusesMoreThanTenOrInvalidTestNumbers() {
        assertThatThrownBy(() -> OtpTestNumbers.parse(List.of("+919000000001", "5000000000")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Entry 2 (5000000000)");
        List<String> eleven = new ArrayList<>();
        for (int i = 1; i <= 11; i++) {
            eleven.add(String.format("+9190000000%02d", i));
        }
        assertThatThrownBy(() -> OtpTestNumbers.parse(eleven))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most 10");
        assertThat(OtpTestNumbers.parse(eleven.subList(0, 10))).hasSize(10);
        assertThat(OtpTestNumbers.parse(List.of())).isEmpty();
    }

    @Test
    void codesAreUniformAndMayStartWithZero() {
        int[] firstDigits = new int[10];
        int draws = 50_000;
        for (int i = 0; i < draws; i++) {
            String code = otp.newCode();
            assertThat(code).hasSize(6).containsOnlyDigits();
            firstDigits[code.charAt(0) - '0']++;
        }
        for (int count : firstDigits) {
            // 5,000 expected for each digit; this range fails about once in a billion runs.
            assertThat(count).isBetween(4_600, 5_400);
        }
    }

    private OtpService service(OtpProperties settings) {
        return new OtpService(redisCommands, rateLimiter, pepper, sender, auditLog, settings);
    }

    private static OtpProperties settings(
            Duration validFor, Duration cooldown, int perHour, int perDay, int perIp) {
        return settings(validFor, cooldown, perHour, perDay, perIp, 30);
    }

    private static OtpProperties settings(
            Duration validFor,
            Duration cooldown,
            int perHour,
            int perDay,
            int perIp,
            int verifyPerIp) {
        return new OtpProperties(
                validFor,
                5,
                cooldown,
                perHour,
                perDay,
                perIp,
                verifyPerIp,
                OtpProperties.Sender.DISABLED,
                false,
                List.of());
    }

    private static OtpProperties withTestNumbers(OtpProperties settings, String... testNumbers) {
        return new OtpProperties(
                settings.validFor(),
                settings.maxAttempts(),
                settings.resendCooldown(),
                settings.perPhonePerHour(),
                settings.perPhonePerDay(),
                settings.perIpPerHour(),
                settings.verifyPerIpPerHour(),
                settings.sender(),
                settings.allowLogSender(),
                List.of(testNumbers));
    }

    /** The real settings, with {@link #TEST_PHONE} as a test number. */
    private OtpService withTestNumber(OtpSender otpSender, OtpProperties settings) {
        return new OtpService(
                redisCommands,
                rateLimiter,
                pepper,
                otpSender,
                auditLog,
                withTestNumbers(settings, "+919000000001"));
    }

    private List<String> auditRows() {
        return jdbc.sql("select type || ' ' || detail::text from audit_events order by id")
                .query(String.class)
                .list();
    }

    private String slot(PhoneNumber phone, OtpPurpose purpose) {
        return pepper.hmacText(Pepper.Use.OTP, "slot", purpose.name(), phone.e164());
    }

    private String onlyKey(String part) {
        Set<String> keys = redis.keys(TestRedis.PREFIX + part + "*");
        assertThat(keys).hasSize(1);
        return keys.iterator().next();
    }

    private static String wrongCode(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    /** Times, process and thread numbers of the log lines, whose digits could match a code. */
    private static String withoutNumbersOfTheLog(String log) {
        return log.replaceAll("\"@timestamp\":\"[^\"]*\"", "")
                .replaceAll("\"pid\":\\d+", "")
                .replaceAll("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", "")
                .replaceAll("\\d{4}-\\d{2}-\\d{2}[T ][\\d:.]+Z?", "");
    }

    private static <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return task.call();
                                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static InetAddress address(String literal) {
        try {
            return InetAddress.getByName(literal);
        } catch (java.net.UnknownHostException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
