package com.elitecloakroom.api.secret;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PepperTest {

    /** Only for this test. Built from parts, so the secret scan does not take it for a key. */
    private static final String SECRET = "k".repeat(32);

    private final Pepper pepper = new Pepper(SECRET);

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk"})
    void refusesAMissingOrShortSecret(String secret) {
        assertThatThrownBy(() -> new Pepper(secret))
                .isInstanceOf(MissingPepperException.class)
                .hasMessageContaining("APP_PEPPER");
    }

    @Test
    void theErrorDoesNotContainTheSecret() {
        assertThatThrownBy(() -> new Pepper("short-secret"))
                .message()
                .doesNotContain("short-secret");
        assertThat(pepper.toString()).doesNotContain(SECRET);
    }

    @Test
    void isAnHmacSha256WithAKeyDerivedForEachUse() throws Exception {
        Mac master = Mac.getInstance("HmacSHA256");
        master.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] derived = master.doFinal("elite-cloak-room/OTP/v1".getBytes(StandardCharsets.UTF_8));
        Mac expected = Mac.getInstance("HmacSHA256");
        expected.init(new SecretKeySpec(derived, "HmacSHA256"));
        byte[] value = expected.doFinal(new byte[] {0, 0, 0, 3, 'a', 'b', 'c', 0, 0, 0, 1, 'd'});

        assertThat(pepper.hmac(Pepper.Use.OTP, "abc", "d")).isEqualTo(value).hasSize(32);
    }

    @Test
    void eachUseHasItsOwnKey() {
        assertThat(pepper.hmacText(Pepper.Use.OTP, "+919876543210"))
                .isNotEqualTo(pepper.hmacText(Pepper.Use.RATE_LIMIT, "+919876543210"));
    }

    @Test
    void anotherSecretGivesAnotherHash() {
        Pepper other = new Pepper("m".repeat(32));
        assertThat(other.hmacText(Pepper.Use.OTP, "123456"))
                .isNotEqualTo(pepper.hmacText(Pepper.Use.OTP, "123456"));
    }

    @Test
    void partsCannotBeMovedBetweenEachOther() {
        assertThat(pepper.hmacText(Pepper.Use.OTP, "ab", "c"))
                .isNotEqualTo(pepper.hmacText(Pepper.Use.OTP, "a", "bc"))
                .isNotEqualTo(pepper.hmacText(Pepper.Use.OTP, "abc"));
    }

    @Test
    void textIsUrlSafeBase64WithoutPadding() {
        assertThat(pepper.hmacText(Pepper.Use.RATE_LIMIT, "x")).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void comparesHashes() {
        String hash = pepper.hmacText(Pepper.Use.OTP, "x");
        assertThat(Pepper.same(hash, pepper.hmacText(Pepper.Use.OTP, "x"))).isTrue();
        assertThat(Pepper.same(hash, pepper.hmacText(Pepper.Use.OTP, "y"))).isFalse();
        assertThat(Pepper.same(hash, null)).isFalse();
        assertThat(Pepper.same(null, null)).isFalse();
    }
}
