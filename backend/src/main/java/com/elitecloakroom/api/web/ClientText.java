package com.elitecloakroom.api.web;

/** Cleans text that a client sends about itself, such as the User-Agent header, before storing. */
public final class ClientText {

    /** Longest User-Agent that is stored. The database refuses longer ones. */
    public static final int MAX_USER_AGENT = 512;

    private ClientText() {}

    /**
     * Removes control characters, which PostgreSQL refuses (NUL) or which could fake log lines, and
     * cuts the text to {@link #MAX_USER_AGENT} characters without splitting one.
     *
     * @return the cleaned text, or {@code null} if nothing is left
     */
    public static String userAgent(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder cleaned = new StringBuilder(Math.min(value.length(), MAX_USER_AGENT));
        int count = 0;
        for (int i = 0; i < value.length() && count < MAX_USER_AGENT; ) {
            int codePoint = value.codePointAt(i);
            i += Character.charCount(codePoint);
            if (Character.isISOControl(codePoint)
                    || Character.getType(codePoint) == Character.SURROGATE) {
                continue;
            }
            cleaned.appendCodePoint(codePoint);
            count++;
        }
        String result = cleaned.toString().strip();
        return result.isEmpty() ? null : result;
    }
}
