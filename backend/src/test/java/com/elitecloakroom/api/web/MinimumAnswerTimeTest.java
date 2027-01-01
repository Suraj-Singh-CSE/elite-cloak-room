package com.elitecloakroom.api.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class MinimumAnswerTimeTest {

    private static final Duration FLOOR = Duration.ofMillis(400);

    /** A clock that the work moves forward, and a sleeper that only records. */
    private final AtomicLong now = new AtomicLong(1_000_000_000L);

    private final List<Duration> slept = new ArrayList<>();
    private final MinimumAnswerTime floor =
            new MinimumAnswerTime(now::get, duration -> slept.add(duration));

    @Test
    void quickWorkWaitsForTheRest() {
        String result = floor.atLeast(FLOOR, () -> work(Duration.ofMillis(150), "done"));

        assertThat(result).isEqualTo("done");
        assertThat(slept).containsExactly(Duration.ofMillis(250));
    }

    @Test
    void slowWorkIsNotSlowedDown() {
        floor.atLeast(FLOOR, () -> work(Duration.ofMillis(400), "exact"));
        floor.atLeast(FLOOR, () -> work(Duration.ofMillis(900), "slow"));

        assertThat(slept).isEmpty();
    }

    @Test
    void anExceptionAlsoWaitsForTheRest() {
        assertThatThrownBy(
                        () ->
                                floor.atLeast(
                                        FLOOR,
                                        () -> {
                                            now.addAndGet(Duration.ofMillis(10).toNanos());
                                            throw new IllegalStateException("refused");
                                        }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("refused");
        assertThat(slept).containsExactly(Duration.ofMillis(390));
    }

    @Test
    void anInterruptStopsTheWaitAndIsKept() {
        MinimumAnswerTime interrupted =
                new MinimumAnswerTime(
                        now::get,
                        duration -> {
                            throw new InterruptedException();
                        });
        try {
            assertThat(interrupted.atLeast(FLOOR, () -> "result")).isEqualTo("result");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void zeroMeansNoWait() {
        assertThat(floor.atLeast(Duration.ZERO, () -> "now")).isEqualTo("now");
        assertThat(slept).isEmpty();
    }

    @Test
    void refusesANegativeFloor() {
        assertThatThrownBy(() -> floor.atLeast(Duration.ofMillis(-1), () -> "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reallyWaitsWithTheSystemClock() {
        MinimumAnswerTime real = new MinimumAnswerTime();
        long start = System.nanoTime();
        real.atLeast(Duration.ofMillis(120), () -> "x");
        assertThat(Duration.ofNanos(System.nanoTime() - start))
                .isGreaterThanOrEqualTo(Duration.ofMillis(120));
    }

    private String work(Duration takes, String result) {
        now.addAndGet(takes.toNanos());
        return result;
    }
}
