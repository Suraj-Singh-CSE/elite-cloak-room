package com.elitecloakroom.api.booking;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.secret.Pepper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The handover codes of visits (D2): a 6-digit code that the student shows at the pick-up and at
 * the return, and that the team checks (the Staff app, later). The only class that makes, reads or
 * checks one.
 *
 * <h2>Storage</h2>
 *
 * The code is drawn from {@link SecureRandom}. The database never holds it in plain text ({@code
 * visit_handover_codes}):
 *
 * <ul>
 *   <li>{@code code_hash}: HMAC-SHA256 of the visit id and the code, with the key of {@link
 *       Pepper.Use#HANDOVER_CODE}. A check compares hashes in constant time and never decrypts.
 *   <li>{@code code_ciphertext}: the code encrypted with AES-256-GCM, under a key derived for this
 *       visit alone ({@link Pepper.Use#HANDOVER_CODE_KEY} and the visit id), a random 12-byte nonce
 *       ({@code code_nonce}) and the visit id as associated data. Only {@link #showForOwner}
 *       decrypts it, so the student can open the code again on another device. A copy of the
 *       database without {@code APP_PEPPER} reveals no code, and a ciphertext moved to another
 *       visit does not open.
 * </ul>
 *
 * If {@code APP_PEPPER} changes, the old codes no longer open: {@link #showForOwner} then makes a
 * new one.
 *
 * <h2>Rules</h2>
 *
 * <ul>
 *   <li>A code exists only for a {@link VisitStatus#SCHEDULED} visit of a paid booking that is not
 *       finished ({@link BookingStatus#isPaid()}, not {@link BookingStatus#DELIVERED}). It is made
 *       the first time the student opens it, and replaced when the student asks ({@link
 *       #rotateForOwner}): a code that may have been seen by someone else is then worthless.
 *   <li>Wrong tries: the {@value #ATTEMPTS_BEFORE_LOCK}th locks the code for 15 minutes; the
 *       {@value #MAX_ATTEMPTS}th ends it, and only a new code helps. Tries are counted under a row
 *       lock. So at most {@value #MAX_ATTEMPTS} guesses of a million per code.
 *   <li>A code is used once ({@code verified_at}).
 *   <li>Every new code, check and failure is an audit event, with ids and counts only.
 * </ul>
 *
 * The API (part 4.1) finds the visit with the owner's user ID, limits how often a student may ask
 * for a new code, and never logs a code.
 */
@Service
public class HandoverCodes {

    static final int DIGITS = 6;
    static final int ATTEMPTS_BEFORE_LOCK = 5;
    static final int MAX_ATTEMPTS = 10;
    static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final Pattern CODE = Pattern.compile("[0-9]{6}");

    /** Whether a code can be used now. */
    public enum State {
        /** Can be checked. */
        ACTIVE,
        /** Too many wrong tries: no check before {@link HandoverCode#lockedUntil()}. */
        LOCKED,
        /** No tries left: the student must ask for a new code. */
        BLOCKED,
        /** Checked by the team already. */
        USED
    }

    /**
     * A code as the owner sees it. Never log it or put it in an error.
     *
     * @param code the 6 digits
     * @param lockedUntil while {@link State#LOCKED}; else {@code null}
     */
    public record HandoverCode(
            UUID visitId, String code, State state, Instant issuedAt, Instant lockedUntil) {

        @Override
        public String toString() {
            return "HandoverCode[visitId=" + visitId + ", state=" + state + "]";
        }
    }

    /** The answer of a check by staff. */
    public enum Check {
        /** Right: the code is used now. */
        VERIFIED,
        /** Wrong; the try was counted. */
        WRONG,
        /** Not checked: too many wrong tries, try later. */
        LOCKED,
        /** Not checked: no tries left, the student needs a new code. */
        BLOCKED,
        /** Not checked: the code was used already. */
        ALREADY_USED,
        /** The visit has no code. */
        NO_CODE
    }

    /** The visit is not the caller's, or it cannot have a code now. */
    public static class UnavailableException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        /** Whether the visit exists for the caller (false: answer 404). */
        private final boolean found;

        UnavailableException(boolean found, String message) {
            super(message);
            this.found = found;
        }

        public boolean isFound() {
            return found;
        }
    }

    private final VisitHandoverCodeRepository codes;
    private final VisitRepository visits;
    private final BookingRepository bookings;
    private final Pepper pepper;
    private final AuditLog audit;
    private final Clock clock;
    private final RandomGenerator random;

    @Autowired
    HandoverCodes(
            VisitHandoverCodeRepository codes,
            VisitRepository visits,
            BookingRepository bookings,
            Pepper pepper,
            AuditLog audit,
            Clock clock) {
        this(codes, visits, bookings, pepper, audit, clock, new SecureRandom());
    }

    /** For tests, with a random source of their own. */
    HandoverCodes(
            VisitHandoverCodeRepository codes,
            VisitRepository visits,
            BookingRepository bookings,
            Pepper pepper,
            AuditLog audit,
            Clock clock,
            RandomGenerator random) {
        this.codes = codes;
        this.visits = visits;
        this.bookings = bookings;
        this.pepper = pepper;
        this.audit = audit;
        this.clock = clock;
        this.random = random;
    }

    /**
     * The code of a visit of this user, made now if it has none (or if the stored one cannot be
     * opened any more).
     *
     * @throws UnavailableException if the visit is not the user's, or cannot have a code now
     */
    @Transactional
    public HandoverCode showForOwner(UUID userId, UUID visitId) {
        Instant now = clock.instant();
        Visit visit = lockEligible(userId, visitId);
        Optional<VisitHandoverCode> stored = codes.findByVisitIdForOwner(visitId, userId);
        if (stored.isPresent()) {
            String code = decrypt(stored.get());
            if (code != null) {
                return view(stored.get(), code, now);
            }
        }
        return issue(userId, visit, stored.orElse(null), now);
    }

    /**
     * A new code for a visit of this user; the old one stops working at once.
     *
     * @throws UnavailableException if the visit is not the user's, cannot have a code now, or its
     *     code was used already
     */
    @Transactional
    public HandoverCode rotateForOwner(UUID userId, UUID visitId) {
        Instant now = clock.instant();
        Visit visit = lockEligible(userId, visitId);
        VisitHandoverCode stored = codes.findByVisitIdForOwner(visitId, userId).orElse(null);
        if (stored != null && stored.getVerifiedAt() != null) {
            throw new UnavailableException(true, "The handover code was used already");
        }
        return issue(userId, visit, stored, now);
    }

    /**
     * Checks a code that the student showed the team. For staff only (the Staff app, later): {@code
     * visitId} comes from the team's own list of visits, never from a student.
     *
     * @param candidate what was typed or scanned; anything but 6 digits is a wrong try
     */
    @Transactional
    public Check verifyForStaff(UUID visitId, String candidate) {
        Instant now = clock.instant();
        Optional<VisitHandoverCode> found = codes.findForSystemByVisitIdForUpdate(visitId);
        if (found.isEmpty()) {
            return Check.NO_CODE;
        }
        VisitHandoverCode stored = found.get();
        if (stored.getVerifiedAt() != null) {
            return Check.ALREADY_USED;
        }
        if (stored.isBlocked(MAX_ATTEMPTS)) {
            return Check.BLOCKED;
        }
        if (stored.isLocked(now)) {
            return Check.LOCKED;
        }
        Visit visit = visits.findForSystemById(visitId).orElseThrow();
        UUID owner = bookings.findForSystemById(visit.getBookingId()).orElseThrow().getUserId();
        boolean right =
                candidate != null
                        && CODE.matcher(candidate).matches()
                        && MessageDigest.isEqual(stored.getCodeHash(), hash(visitId, candidate));
        if (right) {
            stored.markVerified(now);
            codes.save(stored);
            audit.record(
                    AuditEventType.HANDOVER_CODE_VERIFIED,
                    owner,
                    null,
                    null,
                    Map.of("visitId", visitId, "bookingId", visit.getBookingId()));
            return Check.VERIFIED;
        }
        stored.recordFailure(ATTEMPTS_BEFORE_LOCK, MAX_ATTEMPTS, LOCK_DURATION, now);
        codes.save(stored);
        audit.record(
                AuditEventType.HANDOVER_CODE_FAILED,
                owner,
                null,
                null,
                Map.of(
                        "visitId",
                        visitId,
                        "bookingId",
                        visit.getBookingId(),
                        "attempts",
                        stored.getFailedAttempts(),
                        "locked",
                        stored.isLocked(now),
                        "blocked",
                        stored.isBlocked(MAX_ATTEMPTS)));
        return Check.WRONG;
    }

    // --- Helpers ---------------------------------------------------------------------------------

    /**
     * The visit of this user, with its booking locked until the transaction ends (two requests at
     * once make one code, and the status cannot change meanwhile).
     */
    private Visit lockEligible(UUID userId, UUID visitId) {
        Visit visit =
                visits.findByIdForOwner(visitId, userId)
                        .orElseThrow(() -> new UnavailableException(false, "No such visit"));
        Booking booking =
                bookings.findByIdAndUserIdForUpdate(visit.getBookingId(), userId)
                        .orElseThrow(() -> new UnavailableException(false, "No such visit"));
        boolean eligible =
                booking.getStatus().isPaid()
                        && booking.getStatus() != BookingStatus.DELIVERED
                        && visit.getStatus() == VisitStatus.SCHEDULED;
        if (!eligible) {
            throw new UnavailableException(true, "The visit cannot have a handover code now");
        }
        return visit;
    }

    private HandoverCode issue(UUID userId, Visit visit, VisitHandoverCode stored, Instant now) {
        UUID visitId = visit.getId();
        String code = draw();
        byte[] nonce = new byte[NONCE_BYTES];
        SecureRandomHolder.INSTANCE.nextBytes(nonce);
        byte[] hash = hash(visitId, code);
        byte[] ciphertext = encrypt(visitId, code, nonce);
        VisitHandoverCode saved;
        if (stored == null) {
            saved = codes.save(new VisitHandoverCode(visitId, hash, nonce, ciphertext, now));
        } else {
            stored.replace(hash, nonce, ciphertext, now);
            saved = codes.save(stored);
        }
        audit.record(
                AuditEventType.HANDOVER_CODE_ISSUED,
                userId,
                null,
                null,
                Map.of(
                        "visitId",
                        visitId,
                        "bookingId",
                        visit.getBookingId(),
                        "replaced",
                        stored != null));
        return view(saved, code, now);
    }

    private static HandoverCode view(VisitHandoverCode stored, String code, Instant now) {
        State state;
        if (stored.getVerifiedAt() != null) {
            state = State.USED;
        } else if (stored.isBlocked(MAX_ATTEMPTS)) {
            state = State.BLOCKED;
        } else if (stored.isLocked(now)) {
            state = State.LOCKED;
        } else {
            state = State.ACTIVE;
        }
        return new HandoverCode(
                stored.getVisitId(),
                code,
                state,
                stored.getIssuedAt(),
                state == State.LOCKED ? stored.getLockedUntil() : null);
    }

    private String draw() {
        return String.format("%0" + DIGITS + "d", random.nextInt(1_000_000));
    }

    byte[] hash(UUID visitId, String code) {
        return pepper.hmac(Pepper.Use.HANDOVER_CODE, visitId.toString(), code);
    }

    private byte[] encrypt(UUID visitId, String code, byte[] nonce) {
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, visitId, nonce);
            return cipher.doFinal(code.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES-GCM is not available", impossible);
        }
    }

    /** The code, or {@code null} if it cannot be opened (another APP_PEPPER, a damaged row). */
    private String decrypt(VisitHandoverCode stored) {
        try {
            Cipher cipher = cipher(Cipher.DECRYPT_MODE, stored.getVisitId(), stored.getCodeNonce());
            String code =
                    new String(
                            cipher.doFinal(stored.getCodeCiphertext()), StandardCharsets.US_ASCII);
            // The HMAC must agree too: both were made from the same code.
            return CODE.matcher(code).matches()
                            && MessageDigest.isEqual(
                                    stored.getCodeHash(), hash(stored.getVisitId(), code))
                    ? code
                    : null;
        } catch (AEADBadTagException notOurs) {
            return null;
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES-GCM is not available", impossible);
        }
    }

    private Cipher cipher(int mode, UUID visitId, byte[] nonce) throws GeneralSecurityException {
        SecretKeySpec key =
                new SecretKeySpec(
                        pepper.hmac(Pepper.Use.HANDOVER_CODE_KEY, visitId.toString()), "AES");
        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(
                ("elite-cloak-room/handover-code/v1/" + visitId).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    /** Nonces always come from SecureRandom, even when a test gives its own source for codes. */
    private static final class SecureRandomHolder {
        static final SecureRandom INSTANCE = new SecureRandom();
    }
}
