package com.elitecloakroom.api.security;

import java.text.Normalizer;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Hashes passwords with Argon2id, with the parameters that OWASP recommends as the minimum: 19 MiB
 * of memory, 2 iterations, 1 thread, a random 16-byte salt and a 32-byte hash. The result looks
 * like {@code $argon2id$v=19$m=19456,t=2,p=1$<salt>$<hash>}, which {@code
 * users_password_hash_check} accepts; the parameters are part of it.
 *
 * <p>Why not more: the API runs on one small server, and every login that happens at the same time
 * needs its own 19 MiB. At most {@code app.auth.password-hash-concurrency} hashes run at once; the
 * others wait. To make hashing stronger later, raise the numbers here: {@link #needsRehash} then
 * says which stored hashes to replace at the next login.
 *
 * <p>A password is normalized to Unicode NFKC first, so the same password typed on two devices
 * gives the same hash.
 */
@Component
public class PasswordHasher {

    static final int SALT_BYTES = 16;
    static final int HASH_BYTES = 32;
    static final int PARALLELISM = 1;
    static final int MEMORY_KIB = 19 * 1024;
    static final int ITERATIONS = 2;

    /** How long a request waits for a free place before it is answered with 503. */
    private static final long WAIT_SECONDS = 10;

    private final Argon2PasswordEncoder encoder =
            new Argon2PasswordEncoder(SALT_BYTES, HASH_BYTES, PARALLELISM, MEMORY_KIB, ITERATIONS);

    private final Semaphore places;

    /** Compared with when there is no hash, so that the answer takes the same time. */
    private final String dummyHash;

    PasswordHasher(AuthProperties properties) {
        this.places = new Semaphore(properties.passwordHashConcurrency(), true);
        this.dummyHash = encoder.encode("not a password of anyone");
    }

    /**
     * @param password a password that passed {@link PasswordPolicy}
     * @return the hash to store with {@code UserAccount.changePasswordHash}
     */
    public String hash(String password) {
        String normalized = normalize(password);
        if (normalized.codePointCount(0, normalized.length()) > PasswordPolicy.MAX_LENGTH) {
            throw new IllegalArgumentException("The password is longer than the policy allows");
        }
        return limited(() -> encoder.encode(normalized));
    }

    /**
     * Whether a password fits a stored hash. Takes about as long when {@code hash} is {@code null}
     * (no account, or an account without a password), so that the time of the answer does not say
     * whether an account exists.
     *
     * @param hash the stored hash, or {@code null}
     */
    public boolean matches(String password, String hash) {
        if (password == null) {
            return false;
        }
        String normalized = normalize(password);
        if (normalized.codePointCount(0, normalized.length()) > PasswordPolicy.MAX_LENGTH) {
            // No stored password is this long, and hashing it would cost more than usual.
            return false;
        }
        if (hash == null) {
            limited(() -> encoder.matches(normalized, dummyHash));
            return false;
        }
        return limited(() -> encoder.matches(normalized, hash));
    }

    /** Whether a stored hash was made with weaker parameters and should be replaced at login. */
    public boolean needsRehash(String hash) {
        return hash == null || encoder.upgradeEncoding(hash);
    }

    private static String normalize(String password) {
        return Normalizer.normalize(password, Normalizer.Form.NFKC);
    }

    private <T> T limited(java.util.function.Supplier<T> work) {
        boolean acquired;
        try {
            acquired = places.tryAcquire(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (!acquired) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        try {
            return work.get();
        } finally {
            places.release();
        }
    }
}
