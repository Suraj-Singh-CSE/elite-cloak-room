package com.elitecloakroom.api.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.net.InetAddress;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A row of {@code audit_events}. Written once by {@link AuditLog} and never changed; the database
 * refuses changes too.
 */
@Entity
@Immutable
@Table(name = "audit_events")
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AuditEventType type;

    @JdbcTypeCode(SqlTypes.INET)
    private InetAddress ip;

    private String userAgent;

    /** A JSON object, already checked by {@link AuditLog}. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String detail;

    @Column(nullable = false)
    private Instant createdAt;

    /** For Hibernate only. */
    protected AuditEvent() {}

    AuditEvent(
            AuditEventType type,
            UUID userId,
            InetAddress ip,
            String userAgent,
            String detail,
            Instant createdAt) {
        this.type = type;
        this.userId = userId;
        this.ip = ip;
        this.userAgent = userAgent;
        this.detail = detail;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public AuditEventType getType() {
        return type;
    }

    public InetAddress getIp() {
        return ip;
    }

    public String getUserAgent() {
        return userAgent;
    }

    /** The detail as a JSON object. */
    public String getDetail() {
        return detail;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public String toString() {
        return "AuditEvent[id=" + id + ", type=" + type + "]";
    }
}
