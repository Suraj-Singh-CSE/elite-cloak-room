package com.elitecloakroom.api.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import org.hibernate.annotations.Immutable;

/**
 * How many visits of one kind are reserved in one time slot on one day: a row of {@code
 * visit_slot_counters}. Read-only here; change it only with the single statements of {@link
 * VisitSlotCounterRepository}, never by reading, adding and saving.
 */
@Entity
@Immutable
@Table(name = "visit_slot_counters")
public class VisitSlotCounter {

    @EmbeddedId private Key key;

    @Column(nullable = false)
    private int reserved;

    @Column(nullable = false)
    private Instant updatedAt;

    /** For Hibernate only. */
    protected VisitSlotCounter() {}

    public Key getKey() {
        return key;
    }

    public int getReserved() {
        return reserved;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public String toString() {
        return "VisitSlotCounter[" + key + ", reserved=" + reserved + "]";
    }

    /** The primary key: kind, date and slot. */
    @Embeddable
    public static class Key implements Serializable {

        private static final long serialVersionUID = 1L;

        @Enumerated(EnumType.STRING)
        @Column(nullable = false)
        private VisitKind kind;

        @Column(nullable = false)
        private LocalDate visitDate;

        @Column(nullable = false)
        private String slotId;

        /** For Hibernate only. */
        protected Key() {}

        public Key(VisitKind kind, LocalDate visitDate, String slotId) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.visitDate = Objects.requireNonNull(visitDate, "visitDate");
            this.slotId = Objects.requireNonNull(slotId, "slotId");
        }

        public VisitKind getKind() {
            return kind;
        }

        public LocalDate getVisitDate() {
            return visitDate;
        }

        public String getSlotId() {
            return slotId;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key that
                    && kind == that.kind
                    && visitDate.equals(that.visitDate)
                    && slotId.equals(that.slotId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(kind, visitDate, slotId);
        }

        @Override
        public String toString() {
            return kind + " " + visitDate + " " + slotId;
        }
    }
}
