package com.elitecloakroom.api.account;

import com.elitecloakroom.api.security.PasswordPolicy;
import com.elitecloakroom.api.web.ErrorReason;
import com.elitecloakroom.api.web.Problems;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Comparator;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

/**
 * The answer of an {@link AccountException}: the usual problem JSON of {@link Problems}, with a
 * fixed detail, a {@code reason} for the website ({@link ErrorReason}), {@code Retry-After} on 429,
 * and the broken password rules on 422.
 */
final class AccountErrors {

    /**
     * One broken rule of a new password.
     *
     * @param reason what is wrong, such as {@code too-short}: the {@link PasswordPolicy.Problem} in
     *     kebab-case
     * @param rule the line of the D17 checklist it belongs to
     */
    record RuleProblem(String reason, String rule, String message) {}

    private AccountErrors() {}

    static ResponseEntity<ProblemDetail> answer(
            AccountException refused, HttpServletRequest request) {
        ProblemDetail problem = Problems.create(refused.status(), request);
        if (refused.detail() != null) {
            problem.setDetail(refused.detail());
        }
        problem.setProperty("reason", refused.reason().key());
        ResponseEntity.BodyBuilder answer =
                ResponseEntity.status(refused.status())
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (refused.retryAfter() != null) {
            long seconds = Math.max(1, refused.retryAfter().toSeconds());
            problem.setProperty("retryAfter", seconds);
            answer.header(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
        }
        if (!refused.problems().isEmpty()) {
            problem.setProperty("problems", ruleProblems(refused));
        }
        return answer.body(problem);
    }

    private static List<RuleProblem> ruleProblems(AccountException refused) {
        return refused.problems().stream()
                .sorted(Comparator.naturalOrder())
                .map(
                        problem ->
                                new RuleProblem(
                                        ErrorReason.kebabCase(problem),
                                        rule(problem),
                                        "Password " + problem.message()))
                .toList();
    }

    /**
     * The checklist of D17: "At least 8 characters", "One number and one symbol", "Not the same as
     * your old password". The phone number is a rule of the API that the checklist does not show.
     */
    static String rule(PasswordPolicy.Problem problem) {
        return switch (problem) {
            case TOO_SHORT, TOO_LONG -> "LENGTH";
            case NO_NUMBER, NO_SYMBOL -> "NUMBER_AND_SYMBOL";
            case SAME_AS_OLD -> "NOT_OLD";
            case SAME_AS_PHONE -> "NOT_PHONE";
        };
    }
}
