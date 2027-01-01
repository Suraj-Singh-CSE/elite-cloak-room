package com.elitecloakroom.api.support;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where a support issue is. The database has the same list in {@code support_issues_status_check}.
 *
 * <pre>
 * OPEN        → IN_PROGRESS, RESOLVED, CLOSED
 * IN_PROGRESS → OPEN (waiting for the student), RESOLVED, CLOSED
 * RESOLVED    → OPEN (the student says it is not), CLOSED
 * CLOSED: final
 * </pre>
 */
public enum IssueStatus {
    OPEN,
    IN_PROGRESS,
    RESOLVED,
    CLOSED;

    private static final Map<IssueStatus, Set<IssueStatus>> NEXT = new EnumMap<>(IssueStatus.class);

    static {
        allow(OPEN, IN_PROGRESS, RESOLVED, CLOSED);
        allow(IN_PROGRESS, OPEN, RESOLVED, CLOSED);
        allow(RESOLVED, OPEN, CLOSED);
        allow(CLOSED);
    }

    private static void allow(IssueStatus from, IssueStatus... to) {
        Set<IssueStatus> next = EnumSet.noneOf(IssueStatus.class);
        next.addAll(List.of(to));
        NEXT.put(from, Collections.unmodifiableSet(next));
    }

    public boolean canMoveTo(IssueStatus target) {
        return target != null && NEXT.get(this).contains(target);
    }

    /** RESOLVED or CLOSED: {@code resolved_at} is set. */
    public boolean isSettled() {
        return this == RESOLVED || this == CLOSED;
    }
}
