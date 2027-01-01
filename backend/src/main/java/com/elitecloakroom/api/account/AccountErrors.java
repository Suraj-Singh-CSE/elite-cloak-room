package com.elitecloakroom.api.account;

import com.elitecloakroom.api.security.PasswordPolicy;
import com.elitecloakroom.api.web.ProblemWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

/**
 * Writes the answer of an {@link AccountException}: the usual problem JSON, with a {@code code} for
 * the website, {@code Retry-After} on 429, and the broken password rules on 422.
 */
@Component
class AccountErrors {

    /** One broken rule of a new password. */
    record RuleProblem(String code, String rule, String message) {}

    private final ProblemWriter problemWriter;

    AccountErrors(ProblemWriter problemWriter) {
        this.problemWriter = problemWriter;
    }

    void write(AccountException refused, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (refused.retryAfter() != null) {
            response.setHeader(
                    HttpHeaders.RETRY_AFTER, Long.toString(refused.retryAfter().toSeconds()));
        }
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("code", refused.code());
        if (refused.retryAfter() != null) {
            properties.put("retryAfter", refused.retryAfter().toSeconds());
        }
        if (!refused.problems().isEmpty()) {
            properties.put("problems", ruleProblems(refused));
        }
        problemWriter.write(request, response, refused.status(), refused.detail(), properties);
    }

    private static List<RuleProblem> ruleProblems(AccountException refused) {
        return refused.problems().stream()
                .sorted(Comparator.naturalOrder())
                .map(
                        problem ->
                                new RuleProblem(
                                        problem.name(),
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
