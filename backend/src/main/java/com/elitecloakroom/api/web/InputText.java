package com.elitecloakroom.api.web;

import com.elitecloakroom.api.web.ApiRefusal.FieldProblem;
import java.util.List;

/**
 * Checks a text field of a request with the rules of the database ({@code btrim}, a length in
 * characters, no control characters), so the student gets a clear 400 instead of a 500 from a
 * {@code CHECK}. The problem names the field and the rule, never the value.
 */
public final class InputText {

    private InputText() {}

    /**
     * An optional one-line text: surrounding spaces are removed, and an empty text becomes {@code
     * null}.
     *
     * @return the cleaned text or {@code null}; {@code null} also when a problem was added
     */
    public static String optionalLine(
            String field, String value, int maxLength, List<FieldProblem> problems) {
        return check(field, value, maxLength, false, false, problems);
    }

    /** A one-line text that must be there. */
    public static String requiredLine(
            String field, String value, int maxLength, List<FieldProblem> problems) {
        return check(field, value, maxLength, true, false, problems);
    }

    /**
     * An optional text of several lines: like {@link #optionalLine}, but line breaks are allowed
     * ({@code \r\n} becomes {@code \n}).
     */
    public static String optionalText(
            String field, String value, int maxLength, List<FieldProblem> problems) {
        return check(field, value, maxLength, false, true, problems);
    }

    private static String check(
            String field,
            String value,
            int maxLength,
            boolean required,
            boolean lineBreaks,
            List<FieldProblem> problems) {
        String text = value == null ? null : value.replace("\r\n", "\n").strip();
        if (text == null || text.isEmpty()) {
            if (required) {
                problems.add(new FieldProblem(field, "is required"));
            }
            return null;
        }
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            boolean allowed = lineBreaks && codePoint == '\n';
            if (!allowed
                    && (Character.isISOControl(codePoint)
                            || Character.getType(codePoint) == Character.SURROGATE)) {
                problems.add(new FieldProblem(field, "must not contain control characters"));
                return null;
            }
        }
        if (text.codePointCount(0, text.length()) > maxLength) {
            problems.add(
                    new FieldProblem(field, "must be at most " + maxLength + " characters long"));
            return null;
        }
        return text;
    }
}
