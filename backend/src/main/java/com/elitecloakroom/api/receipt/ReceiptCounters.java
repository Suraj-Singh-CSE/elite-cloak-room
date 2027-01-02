package com.elitecloakroom.api.receipt;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes the next receipt number of a financial year from {@code receipt_counters}, in one
 * statement: {@code INSERT ... ON CONFLICT DO UPDATE SET last_number = last_number + 1 RETURNING}.
 *
 * <p>It must run in the transaction that stores the receipt ({@link Propagation#MANDATORY}). The
 * counter row then stays locked until that transaction ends, so two receipts are numbered one after
 * the other; and if the transaction is rolled back, the number goes back with it, so a failure or a
 * retry leaves no gap. Never read the number, add one and write it back.
 */
@Component
class ReceiptCounters {

    private static final Pattern YEAR = Pattern.compile("[0-9]{4}-[0-9]{2}");

    @PersistenceContext private EntityManager entityManager;

    /**
     * @param financialYear such as {@code 2026-27}
     * @return the new number, from 1
     */
    @Transactional(propagation = Propagation.MANDATORY)
    int next(String financialYear, Instant now) {
        if (financialYear == null || !YEAR.matcher(financialYear).matches()) {
            throw new IllegalArgumentException("Not a financial year");
        }
        Object number =
                entityManager
                        .createNativeQuery(
                                "insert into receipt_counters (financial_year, last_number,"
                                        + " updated_at) values (:year, 1, :now)"
                                        + " on conflict (financial_year) do update set"
                                        + " last_number = receipt_counters.last_number + 1,"
                                        + " updated_at = excluded.updated_at"
                                        + " returning last_number")
                        .setParameter("year", financialYear)
                        .setParameter("now", now)
                        .getSingleResult();
        return ((Number) number).intValue();
    }
}
