package com.elitecloakroom.api.address;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every read takes the ID of the owner, so an address of another student is never found: it looks
 * the same as one that does not exist. There is deliberately no {@code findById} and no {@code
 * delete}: addresses are archived.
 */
public interface AddressRepository extends Repository<Address, UUID> {

    Address save(Address address);

    /** The address, if it belongs to this user; archived addresses included. */
    Optional<Address> findByIdAndUserId(UUID id, UUID userId);

    /** The addresses the student can still choose, the oldest first. */
    List<Address> findByUserIdAndArchivedAtIsNullOrderByCreatedAtAscIdAsc(UUID userId);

    /** The default address of the user, if there is one. */
    Optional<Address> findByUserIdAndIsDefaultTrue(UUID userId);

    /**
     * Removes the default mark of every address of the user, in one statement, before another
     * address becomes the default (the database allows one). Entities already loaded are detached.
     *
     * @return how many addresses were changed: 0 or 1
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            "update Address a set a.isDefault = false, a.updatedAt = :now,"
                    + " a.version = a.version + 1"
                    + " where a.userId = :userId and a.isDefault = true")
    int clearDefault(@Param("userId") UUID userId, @Param("now") Instant now);
}
