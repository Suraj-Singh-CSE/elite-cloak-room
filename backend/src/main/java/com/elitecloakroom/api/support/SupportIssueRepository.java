package com.elitecloakroom.api.support;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Reads for a student take the owner's user ID, so another student's issue looks like one that does
 * not exist. Methods named {@code ...ForSystem...} are for staff. There is deliberately no {@code
 * findById}, {@code findAll} or {@code delete}.
 */
public interface SupportIssueRepository extends Repository<SupportIssue, UUID> {

    SupportIssue save(SupportIssue issue);

    Optional<SupportIssue> findByIdAndUserId(UUID id, UUID userId);

    Optional<SupportIssue> findByReferenceAndUserId(String reference, UUID userId);

    /** The issues of a user, the newest first. */
    List<SupportIssue> findByUserIdOrderByCreatedAtDescIdDesc(UUID userId, Limit limit);

    /** The issues of one booking of a user, the newest first. */
    List<SupportIssue> findByUserIdAndBookingIdOrderByCreatedAtDescIdDesc(
            UUID userId, UUID bookingId);

    /** Whether any issue has this reference. Says nothing about its owner; used to make one. */
    boolean existsByReference(String reference);

    /** Without an owner check, locked until the transaction ends: for staff changing the status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from SupportIssue i where i.id = :id")
    Optional<SupportIssue> findForSystemByIdForUpdate(@Param("id") UUID id);
}
