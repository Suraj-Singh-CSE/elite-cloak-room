package com.elitecloakroom.api.web;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Makes an answer take at least a fixed time, so that its time does not reveal which way the work
 * went. For example, a sign-up for a new number writes an audit row and sends an SMS, while one for
 * a number that has an account does neither: without a floor, the quicker answer would tell that
 * the number has an account.
 *
 * <p>The floor covers every way out of the work, including an exception (a 429 from a limit, a 400
 * for a field): the remainder is slept before it is passed on. Work that takes longer than the
 * floor is not slowed down further, so the floor must be above what the slow way usually takes.
 * Work that may take very long, such as a call to an SMS provider, belongs in the background.
 *
 * <p>Time is measured with {@link System#nanoTime()}, which does not jump when the clock of the
 * server is changed. If the thread is interrupted while it waits, it stops waiting, keeps the
 * interrupt flag set and returns the result.
 */
@Component
public class MinimumAnswerTime {

    /** Waits, as {@link Thread#sleep(Duration)} does. */
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final LongSupplier nanoTime;
    private final Sleeper sleeper;

    MinimumAnswerTime() {
        this(System::nanoTime, Thread::sleep);
    }

    MinimumAnswerTime(LongSupplier nanoTime, Sleeper sleeper) {
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
    }

    /**
     * Runs the work and returns its result, or throws its exception, not before {@code floor} has
     * passed since the start.
     *
     * @param floor zero or more
     */
    public <T> T atLeast(Duration floor, Supplier<T> work) {
        Objects.requireNonNull(floor, "floor");
        Objects.requireNonNull(work, "work");
        if (floor.isNegative()) {
            throw new IllegalArgumentException("The floor must not be negative");
        }
        long start = nanoTime.getAsLong();
        try {
            return work.get();
        } finally {
            waitForTheRest(start, floor);
        }
    }

    private void waitForTheRest(long start, Duration floor) {
        long elapsed = nanoTime.getAsLong() - start;
        long rest = floor.toNanos() - elapsed;
        if (rest <= 0) {
            return;
        }
        try {
            sleeper.sleep(Duration.ofNanos(rest));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
