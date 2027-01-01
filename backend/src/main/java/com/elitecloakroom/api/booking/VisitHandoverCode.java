package com.elitecloakroom.api.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The handover code of one visit: a row of {@code visit_handover_codes}. Never the code itself: its
 * HMAC (to check it) and a copy encrypted with AES-256-GCM (so the owner can see it again). Made
 * and read only by {@link HandoverCodes}, which holds the keys.
 *
 * <p>Wrong tries are counted here, under a row lock, so parallel guesses count exactly: {@value
 * HandoverCodes#ATTEMPTS_BEFORE_LOCK} lock the code for {@link HandoverCodes#LOCK_DURATION}, and
 * {@value HandoverCodes#MAX_ATTEMPTS} end it until the student asks for a new one.
 */
@Entity
@Table(name = "visit_handover_codes")
public class VisitHandoverCode {

    @Id private UUID visitId;

    @Version private Long version;

    @Column(nullable = false)
    private byte[] codeHash;

    @Column(nullable = false)
    private byte[] codeNonce;

    @Column(nullable = false)
    private byte[] codeCiphertext;

    @Column(nullable = false)
    private Instant issuedAt;

    private Instant verifiedAt;

    @Column(nullable = false)
    private int failedAttempts;

    private Instant lockedUntil;

    /** For Hibernate only. */
    protected VisitHandoverCode() {}

    VisitHandoverCode(UUID visitId, byte[] hash, byte[] nonce, byte[] ciphertext, Instant now) {
        this.visitId = Objects.requireNonNull(visitId, "visitId");
        replace(hash, nonce, ciphertext, now);
    }

    /** A new code for the same visit: the tries and the lock start again. */
    void replace(byte[] hash, byte[] nonce, byte[] ciphertext, Instant now) {
        if (verifiedAt != null) {
            throw new IllegalStateException("A handover code that was used cannot be replaced");
        }
        this.codeHash = Objects.requireNonNull(hash, "hash").clone();
        this.codeNonce = Objects.requireNonNull(nonce, "nonce").clone();
        this.codeCiphertext = Objects.requireNonNull(ciphertext, "ciphertext").clone();
        this.issuedAt = Objects.requireNonNull(now, "now");
        this.failedAttempts = 0;
        this.lockedUntil = null;
    }

    /**
     * Counts a wrong try. The {@code lockAfter}-th locks the code for {@code lockFor}; the {@code
     * max}-th ends it.
     */
    void recordFailure(int lockAfter, int max, Duration lockFor, Instant now) {
        if (isBlocked(max)) {
            throw new IllegalStateException("The code has no tries left");
        }
        failedAttempts++;
        if (failedAttempts == lockAfter) {
            lockedUntil = now.plus(lockFor);
        } else if (failedAttempts >= max) {
            lockedUntil = null;
        }
    }

    void markVerified(Instant now) {
        if (verifiedAt != null) {
            throw new IllegalStateException("The handover code was used already");
        }
        this.verifiedAt = Objects.requireNonNull(now, "now");
        this.lockedUntil = null;
    }

    boolean isLocked(Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil);
    }

    boolean isBlocked(int max) {
        return failedAttempts >= max;
    }

    public UUID getVisitId() {
        return visitId;
    }

    byte[] getCodeHash() {
        return codeHash.clone();
    }

    byte[] getCodeNonce() {
        return codeNonce.clone();
    }

    byte[] getCodeCiphertext() {
        return codeCiphertext.clone();
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }

    public int getFailedAttempts() {
        return failedAttempts;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    /** The visit only: nothing of the code, not even its hash. */
    @Override
    public String toString() {
        return "VisitHandoverCode[visitId=" + visitId + "]";
    }
}
