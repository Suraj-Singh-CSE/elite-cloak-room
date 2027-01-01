package com.elitecloakroom.api.booking;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spring Data uses this class for {@link BookingRepository#save} instead of its own (a repository
 * fragment takes precedence). The booking is persisted first, so its row is inserted before its
 * events, which refer to it.
 */
class BookingSavingImpl implements BookingSaving {

    @PersistenceContext private EntityManager entityManager;

    @Override
    @Transactional
    public Booking save(Booking booking) {
        Booking managed;
        if (booking.getVersion() == null) {
            entityManager.persist(booking);
            managed = booking;
        } else {
            managed = entityManager.merge(booking);
        }
        for (BookingStatusEvent event : booking.takePendingStatusEvents()) {
            entityManager.persist(event);
        }
        return managed;
    }
}
