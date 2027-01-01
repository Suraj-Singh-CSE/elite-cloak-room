package com.elitecloakroom.api.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.redis.RedisUnavailableException;
import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.secret.Pepper;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

@SpringBootTest
class RateLimiterTest {

    private static final Duration HOUR = Duration.ofHours(1);

    @Autowired private RateLimiter limiter;
    @Autowired private StringRedisTemplate redis;
    @Autowired private Pepper pepper;

    @BeforeEach
    void deleteKeys() {
        TestRedis.deleteTestKeys(redis);
    }

    @Test
    void allowsUpToTheLimitAndThenRefuses() {
        for (int i = 0; i < 3; i++) {
            RateLimitDecision decision = limiter.check("test", "subject", 3, HOUR);
            assertThat(decision.allowed()).isTrue();
            assertThat(decision.retryAfter()).isZero();
            assertThat(decision.remaining()).isEqualTo(2 - i);
        }
        RateLimitDecision refused = limiter.check("test", "subject", 3, HOUR);
        assertThat(refused.allowed()).isFalse();
        assertThat(refused.remaining()).isZero();
        assertThat(refused.retryAfter())
                .isGreaterThan(HOUR.minusSeconds(5))
                .isLessThanOrEqualTo(HOUR);
    }

    @Test
    void subjectsAndBucketsAreCountedApart() {
        assertThat(limiter.check("test", "a", 1, HOUR).allowed()).isTrue();
        assertThat(limiter.check("test", "b", 1, HOUR).allowed()).isTrue();
        assertThat(limiter.check("other", "a", 1, HOUR).allowed()).isTrue();
        assertThat(limiter.check("test", "a", 1, HOUR).allowed()).isFalse();
    }

    @Test
    void theWindowSlidesInsteadOfStartingAgainAtAFixedTime() throws Exception {
        Duration window = Duration.ofMillis(1500);
        assertThat(limiter.check("test", "s", 2, window).allowed()).isTrue();
        Thread.sleep(800);
        assertThat(limiter.check("test", "s", 2, window).allowed()).isTrue();
        RateLimitDecision refused = limiter.check("test", "s", 2, window);
        assertThat(refused.allowed()).isFalse();
        // The first call leaves the window about 700 ms from now; rounded up to a whole second.
        assertThat(refused.retryAfter()).isEqualTo(Duration.ofSeconds(1));

        Thread.sleep(900);
        // The first call has left the window, the second has not: one place is free.
        assertThat(limiter.check("test", "s", 2, window).allowed()).isTrue();
        assertThat(limiter.check("test", "s", 2, window).allowed()).isFalse();
    }

    @Test
    void refusedCallsAreNotCountedSoWaitingHelps() throws Exception {
        Duration window = Duration.ofMillis(600);
        assertThat(limiter.check("test", "s", 1, window).allowed()).isTrue();
        for (int i = 0; i < 20; i++) {
            assertThat(limiter.check("test", "s", 1, window).allowed()).isFalse();
        }
        Thread.sleep(700);
        assertThat(limiter.check("test", "s", 1, window).allowed()).isTrue();
    }

    @Test
    void keysExpireWithTheWindow() {
        limiter.check("test", "s", 5, Duration.ofSeconds(30));
        Set<String> keys = redis.keys(TestRedis.PREFIX + "rl:*");
        assertThat(keys).hasSize(1);
        Long ttl = redis.getExpire(keys.iterator().next());
        assertThat(ttl).isBetween(25L, 30L);
    }

    @Test
    void severalLimitsCountACallInAllOrInNone() {
        RateLimit tight = new RateLimit("tight", "s", 1, HOUR);
        RateLimit loose = new RateLimit("loose", "s", 5, HOUR);

        RateLimitDecision first = limiter.check(List.of(tight, loose));
        assertThat(first.allowed()).isTrue();
        assertThat(first.remaining()).isZero();

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.check(List.of(tight, loose)).allowed()).isFalse();
        }
        // The refused calls were not counted in the loose limit either.
        assertThat(redis.opsForZSet().zCard(limiter.key(loose))).isEqualTo(1);
        assertThat(limiter.check(List.of(loose)).remaining()).isEqualTo(3);
    }

    @Test
    void parallelCallsNeverGetMoreThanTheLimit() throws Exception {
        int threads = 40;
        int limit = 7;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < threads * 3; i++) {
                Callable<Boolean> call =
                        () -> {
                            start.await();
                            return limiter.check("race", "s", limit, HOUR).allowed();
                        };
                results.add(pool.submit(call));
            }
            start.countDown();
            int allowed = 0;
            for (Future<Boolean> result : results) {
                allowed += result.get() ? 1 : 0;
            }
            assertThat(allowed).isEqualTo(limit);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void storesOnlyAnHmacOfTheSubject() {
        String phone = "phone:+919876543210";
        limiter.check("test", phone, 3, HOUR);
        limiter.check("test", "ip4:203.0.113.7", 3, HOUR);

        Set<String> keys = redis.keys(TestRedis.PREFIX + "*");
        assertThat(keys)
                .containsExactlyInAnyOrder(
                        TestRedis.PREFIX
                                + "rl:test:3600000:"
                                + pepper.hmacText(Pepper.Use.RATE_LIMIT, phone),
                        TestRedis.PREFIX
                                + "rl:test:3600000:"
                                + pepper.hmacText(Pepper.Use.RATE_LIMIT, "ip4:203.0.113.7"));
        for (String key : keys) {
            assertThat(key).doesNotContain("9876543210", "203.0.113.7");
            for (String member : redis.opsForZSet().range(key, 0, -1)) {
                // A random UUID for each call, nothing about the subject.
                assertThat(member).matches("[0-9a-f-]{36}");
            }
        }
    }

    @Test
    void refusesBadLimits() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> limiter.check("Bad Name", "s", 1, HOUR));
        assertThatIllegalArgumentException().isThrownBy(() -> limiter.check("a:b", "s", 1, HOUR));
        assertThatIllegalArgumentException().isThrownBy(() -> limiter.check("test", "", 1, HOUR));
        assertThatIllegalArgumentException().isThrownBy(() -> limiter.check("test", "s", 0, HOUR));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> limiter.check("test", "s", 1001, HOUR));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> limiter.check("test", "s", 1, Duration.ZERO));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> limiter.check("test", "s", 1, Duration.ofDays(8)));
        assertThatIllegalArgumentException().isThrownBy(() -> limiter.check(List.of()));
        assertThat(new RateLimit("test", "phone:+919876543210", 1, HOUR).toString())
                .doesNotContain("9876543210");
    }

    @Test
    void failsClosedWhenRedisCannotBeReached() {
        try (TestRedis.Unreachable down = TestRedis.unreachable()) {
            RateLimiter broken = new RateLimiter(down.commands(), pepper);
            long start = System.nanoTime();
            assertThatThrownBy(() -> broken.check("test", "s", 5, HOUR))
                    .isInstanceOf(RedisUnavailableException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isLessThan(Duration.ofSeconds(5));
        }
    }

    @Test
    void failsClosedWhenRedisDoesNotAnswerInTime() throws Exception {
        limiter.check("test", "warm-up", 5, HOUR);
        // Makes Redis hold every command of every client for 2 seconds.
        redis.execute((RedisCallback<Object>) connection -> pause(connection, "2000"));
        try {
            long start = System.nanoTime();
            assertThatThrownBy(() -> limiter.check("test", "s", 5, HOUR))
                    .isInstanceOf(RedisUnavailableException.class);
            // The command timeout of application.yaml is 1 second.
            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isLessThan(Duration.ofMillis(1900));
        } finally {
            Thread.sleep(2200);
        }
        // Afterwards it works again without a restart.
        assertThat(limiter.check("test", "s", 5, HOUR).allowed()).isTrue();
    }

    private static Object pause(RedisConnection connection, String millis) {
        return connection.execute(
                "CLIENT",
                "PAUSE".getBytes(StandardCharsets.US_ASCII),
                millis.getBytes(StandardCharsets.US_ASCII));
    }
}
