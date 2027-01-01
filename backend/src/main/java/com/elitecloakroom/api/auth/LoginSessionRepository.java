package com.elitecloakroom.api.auth;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LoginSessionRepository extends JpaRepository<LoginSession, UUID> {

    /** Takes the SHA-256 hash of the refresh token that the client sent. */
    Optional<LoginSession> findByTokenHash(byte[] tokenHash);

    /**
     * The same, but locks the row until the transaction ends ({@code select ... for update}). A
     * second request with the same token waits, then sees what the first one changed. Use it only
     * inside a transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from LoginSession s where s.tokenHash = :tokenHash")
    Optional<LoginSession> findByTokenHashForUpdate(@Param("tokenHash") byte[] tokenHash);

    @Query(
            "select s from LoginSession s where s.userId = :userId and s.revokedAt is null"
                    + " and s.expiresAt > :now order by s.createdAt desc")
    List<LoginSession> findActiveByUserId(@Param("userId") UUID userId, @Param("now") Instant now);

    /**
     * Ends every session of a family that is still open, in one statement, for example when a
     * rotated token is used again.
     *
     * @return how many sessions were ended
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "update LoginSession s set s.revokedAt = :now, s.revokeReason = :reason,"
                    + " s.version = s.version + 1"
                    + " where s.familyId = :familyId and s.revokedAt is null")
    int revokeFamily(
            @Param("familyId") UUID familyId,
            @Param("reason") RevokeReason reason,
            @Param("now") Instant now);

    /**
     * Ends every open session of a user, for example after a password change.
     *
     * @return how many sessions were ended
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "update LoginSession s set s.revokedAt = :now, s.revokeReason = :reason,"
                    + " s.version = s.version + 1"
                    + " where s.userId = :userId and s.revokedAt is null")
    int revokeAllForUser(
            @Param("userId") UUID userId,
            @Param("reason") RevokeReason reason,
            @Param("now") Instant now);

    /**
     * Ends every open session of a user except those of one family: the login that asked for it,
     * for example when the password is changed.
     *
     * @return how many sessions were ended
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "update LoginSession s set s.revokedAt = :now, s.revokeReason = :reason,"
                    + " s.version = s.version + 1"
                    + " where s.userId = :userId and s.familyId <> :keepFamilyId"
                    + " and s.revokedAt is null")
    int revokeAllForUserExceptFamily(
            @Param("userId") UUID userId,
            @Param("keepFamilyId") UUID keepFamilyId,
            @Param("reason") RevokeReason reason,
            @Param("now") Instant now);

    /**
     * Deletes sessions that expired before {@code cutoff}.
     *
     * @return how many were deleted
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from LoginSession s where s.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
}
