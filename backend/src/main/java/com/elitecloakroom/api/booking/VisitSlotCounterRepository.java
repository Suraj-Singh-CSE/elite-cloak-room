package com.elitecloakroom.api.booking;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * The time-slot capacity, reserved and released in single statements, so two students can never
 * both take the last place: PostgreSQL locks the row for the {@code UPDATE}, and the second one
 * sees the new count. Part 3.2 decides when to reserve and release; the capacity is {@code
 * visits.slotCapacity} of settings.json.
 */
public interface VisitSlotCounterRepository
        extends Repository<VisitSlotCounter, VisitSlotCounter.Key> {

    Optional<VisitSlotCounter> findById(VisitSlotCounter.Key key);

    /** Every counter of one kind from {@code from} to {@code to}, both included: one query. */
    @Query(
            "select c from VisitSlotCounter c where c.key.kind = :kind"
                    + " and c.key.visitDate between :from and :to")
    List<VisitSlotCounter> findByKindBetween(
            @Param("kind") VisitKind kind,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * Takes one place in the slot if fewer than {@code capacity} are taken. Joins the transaction
     * of the caller, so a rollback gives the place back.
     *
     * @return {@code true} if a place was taken, {@code false} if the slot is full
     */
    @Transactional
    default boolean reserve(
            VisitKind kind, LocalDate date, String slotId, int capacity, Instant now) {
        createIfMissing(kind.name(), date, slotId, now);
        return reserveIfRoom(kind.name(), date, slotId, capacity, now) == 1;
    }

    /**
     * Gives one place back. Never goes below 0.
     *
     * @return {@code true} if a place was given back
     */
    @Transactional
    default boolean release(VisitKind kind, LocalDate date, String slotId, Instant now) {
        return releaseIfTaken(kind.name(), date, slotId, now) == 1;
    }

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value =
                    "insert into visit_slot_counters (kind, visit_date, slot_id, reserved,"
                            + " updated_at) values (:kind, :date, :slotId, 0, :now)"
                            + " on conflict (kind, visit_date, slot_id) do nothing",
            nativeQuery = true)
    int createIfMissing(
            @Param("kind") String kind,
            @Param("date") LocalDate date,
            @Param("slotId") String slotId,
            @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value =
                    "update visit_slot_counters set reserved = reserved + 1, updated_at = :now"
                            + " where kind = :kind and visit_date = :date and slot_id = :slotId"
                            + " and reserved < :capacity",
            nativeQuery = true)
    int reserveIfRoom(
            @Param("kind") String kind,
            @Param("date") LocalDate date,
            @Param("slotId") String slotId,
            @Param("capacity") int capacity,
            @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value =
                    "update visit_slot_counters set reserved = reserved - 1, updated_at = :now"
                            + " where kind = :kind and visit_date = :date and slot_id = :slotId"
                            + " and reserved > 0",
            nativeQuery = true)
    int releaseIfTaken(
            @Param("kind") String kind,
            @Param("date") LocalDate date,
            @Param("slotId") String slotId,
            @Param("now") Instant now);
}
