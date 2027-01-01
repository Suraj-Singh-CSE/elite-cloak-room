package com.elitecloakroom.api.pricing;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.core.io.Resource;

/**
 * The version of the settings a price was worked out with: SHA-256 of the exact bytes of
 * settings.json, in lower-case hex. Worked out once at start-up from the same file the settings are
 * read from.
 *
 * <p>The raw bytes, not a re-written JSON: anyone can check an old price with {@code sha256sum
 * packages/config/settings.json} at the commit of that time, with no Java and no rule for how JSON
 * is re-written. Any change of the file, even of a space or a contact detail, gives a new version;
 * that is harmless, the version only tells which file was used.
 */
public final class SettingsVersion {

    private SettingsVersion() {}

    /** SHA-256 in lower-case hex of these bytes. */
    public static String of(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            // Every Java runtime must have SHA-256.
            throw new IllegalStateException(impossible);
        }
    }

    /** SHA-256 in lower-case hex of the content of the file. */
    public static String of(Resource file) {
        try (InputStream content = file.getInputStream()) {
            return of(content.readAllBytes());
        } catch (IOException exception) {
            throw new UncheckedIOException("settings.json cannot be read", exception);
        }
    }
}
