package com.elitecloakroom.api.auth;

import com.elitecloakroom.api.web.ClientText;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.net.InetAddress;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One refresh token: a row of {@code sessions}. Only the SHA-256 hash of the token is kept, so a
 * copy of the database cannot be used to log in.
 *
 * <p>Rotation: when a token is used, its session is {@linkplain #replaceWith replaced} by a new
 * session of the same family. If a replaced token comes back, the whole family is ended with {@link
 * LoginSessionRepository#revokeFamily}.
 */
@Entity
@Table(name = "sessions")
public class LoginSession {

    /** Length of a SHA-256 hash. */
    public static final int TOKEN_HASH_LENGTH = 32;

    @Id private UUID id;

    @Version private Long version;

    @Column(nullable = false, updatable = false)
    private UUID userId;

    @Column(nullable = false, updatable = false)
    private UUID familyId;

    @Column(nullable = false, updatable = false)
    private byte[] tokenHash;

    private UUID replacedBy;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant lastUsedAt;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    private Instant revokedAt;

    @Enumerated(EnumType.STRING)
    private RevokeReason revokeReason;

    @Column(updatable = false)
    private String userAgent;

    @JdbcTypeCode(SqlTypes.INET)
    @Column(updatable = false)
    private InetAddress ip;

    /** For Hibernate only. */
    protected LoginSession() {}

    /**
     * @param familyId a new random UUID at login, or the family of the session that is rotated
     * @param tokenHash SHA-256 of the refresh token, never the token
     * @param userAgent the User-Agent header; it is cleaned and cut here
     * @param ip the address of the client, or {@code null}
     */
    public LoginSession(
            UUID userId,
            UUID familyId,
            byte[] tokenHash,
            Instant now,
            Instant expiresAt,
            String userAgent,
            InetAddress ip) {
        Objects.requireNonNull(tokenHash, "tokenHash");
        if (tokenHash.length != TOKEN_HASH_LENGTH) {
            throw new IllegalArgumentException("tokenHash must be a SHA-256 hash");
        }
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (!expiresAt.isAfter(now)) {
            throw new IllegalArgumentException("expiresAt must be after now");
        }
        this.id = UUID.randomUUID();
        this.userId = Objects.requireNonNull(userId, "userId");
        this.familyId = Objects.requireNonNull(familyId, "familyId");
        this.tokenHash = tokenHash.clone();
        this.createdAt = now;
        this.expiresAt = expiresAt;
        this.userAgent = ClientText.userAgent(userAgent);
        this.ip = ip;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public byte[] getTokenHash() {
        return tokenHash.clone();
    }

    public UUID getReplacedBy() {
        return replacedBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public RevokeReason getRevokeReason() {
        return revokeReason;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public InetAddress getIp() {
        return ip;
    }

    /** Not ended early and not expired. */
    public boolean isActive(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }

    public void markUsed(Instant now) {
        this.lastUsedAt = Objects.requireNonNull(now, "now");
    }

    /** Ends the session. A session that has already ended keeps its first reason. */
    public void revoke(RevokeReason reason, Instant now) {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(now, "now");
        if (revokedAt == null) {
            this.revokedAt = now;
            this.revokeReason = reason;
        }
    }

    /** Ends the session because its token was rotated into {@code next}. */
    public void replaceWith(LoginSession next, Instant now) {
        if (revokedAt != null) {
            throw new IllegalStateException("The session has already ended");
        }
        if (!next.familyId.equals(familyId) || !next.userId.equals(userId)) {
            throw new IllegalArgumentException("next must belong to the same family and user");
        }
        this.lastUsedAt = now;
        this.replacedBy = next.id;
        revoke(RevokeReason.ROTATED, now);
    }

    /** The same row. The ID is set when the object is made, so it never changes. */
    @Override
    public boolean equals(Object other) {
        return other instanceof LoginSession that && id.equals(that.getId());
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** Only the IDs: the hash must never be in the log. */
    @Override
    public String toString() {
        return "LoginSession[id=" + id + ", userId=" + userId + "]";
    }
}
