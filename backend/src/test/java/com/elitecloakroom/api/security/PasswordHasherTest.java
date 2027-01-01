package com.elitecloakroom.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;

class PasswordHasherTest {

    /** {@code users_password_hash_check} of the first migration. */
    private static final Pattern DATABASE_CHECK =
            Pattern.compile("^(\\{[A-Za-z0-9@._-]+\\})?\\$(argon2id|2[aby])\\$.*");

    private final PasswordHasher hasher = new PasswordHasher(TestAuthProperties.create());

    @Test
    void hashesWithArgon2idAndTheOwaspParameters() {
        String hash = hasher.hash("Secret#123");

        assertThat(hash)
                .startsWith("$argon2id$v=19$m=19456,t=2,p=1$")
                .matches(DATABASE_CHECK)
                .hasSizeLessThanOrEqualTo(255)
                .doesNotContain("Secret#123");
        assertThat(hasher.matches("Secret#123", hash)).isTrue();
        assertThat(hasher.matches("Secret#124", hash)).isFalse();
        assertThat(hasher.matches("secret#123", hash)).isFalse();
        assertThat(hasher.needsRehash(hash)).isFalse();
    }

    @Test
    void usesANewSaltEveryTime() {
        assertThat(hasher.hash("Secret#123")).isNotEqualTo(hasher.hash("Secret#123"));
    }

    @Test
    void theSamePasswordTypedDifferentlyGivesTheSameResult() {
        // "é" as one character, and as "e" with a combining accent.
        String hash = hasher.hash("Caf\u00e9#1234");
        assertThat(hasher.matches("Cafe\u0301#1234", hash)).isTrue();
    }

    @Test
    void noHashMeansNoMatch() {
        assertThat(hasher.matches("Secret#123", null)).isFalse();
        assertThat(hasher.matches(null, hasher.hash("Secret#123"))).isFalse();
    }

    @Test
    void tooLongPasswordsAreNeitherHashedNorCompared() {
        String tooLong = "a1#" + "b".repeat(PasswordPolicy.MAX_LENGTH);
        assertThatThrownBy(() -> hasher.hash(tooLong))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining(tooLong);
        assertThat(hasher.matches(tooLong, hasher.hash("Secret#123"))).isFalse();

        String longest = "a1#" + "b".repeat(PasswordPolicy.MAX_LENGTH - 3);
        assertThat(hasher.matches(longest, hasher.hash(longest))).isTrue();
    }

    @Test
    void weakerHashesAreMarkedForReplacement() {
        String weak = new Argon2PasswordEncoder(16, 32, 1, 4096, 1).encode("Secret#123");
        assertThat(hasher.matches("Secret#123", weak)).isTrue();
        assertThat(hasher.needsRehash(weak)).isTrue();
        assertThat(hasher.needsRehash(null)).isTrue();
    }
}
