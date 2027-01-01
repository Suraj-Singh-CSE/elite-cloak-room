package com.elitecloakroom.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class JwtKeysTest {

    static String randomKey(int bytes) {
        byte[] key = new byte[bytes];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    @Test
    void readsABase64Key() {
        String secret = randomKey(32);
        JwtKeys keys = JwtKeys.of(secret, "", false);
        assertThat(keys.current().toByteArray()).isEqualTo(Base64.getDecoder().decode(secret));
        assertThat(keys.verificationKeys().getKeys()).hasSize(1);
        assertThat(keys.toString()).doesNotContain(secret);
    }

    @Test
    void acceptsTheUrlAlphabetAndMissingPadding() {
        byte[] bytes = Base64.getDecoder().decode(randomKey(33));
        String url = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        assertThat(JwtKeys.of(url, null, false).current().toByteArray()).isEqualTo(bytes);
        assertThat(JwtKeys.of(" " + url + "\n", null, false).current().toByteArray())
                .isEqualTo(bytes);
    }

    @Test
    void refusesAMissingKey() {
        for (String missing : new String[] {null, "", "   "}) {
            assertThatThrownBy(() -> JwtKeys.of(missing, null, false))
                    .isInstanceOf(InvalidJwtSecretException.class)
                    .hasMessage("JWT_SECRET is not set. The API needs it to sign access tokens.");
        }
    }

    @Test
    void refusesAShortKeyWithoutShowingIt() {
        String secret = randomKey(31);
        assertThatThrownBy(() -> JwtKeys.of(secret, null, false))
                .isInstanceOf(InvalidJwtSecretException.class)
                .hasMessage(
                        "JWT_SECRET is too short: it has 31 bytes, and HS256 needs at least 32.")
                .hasMessageNotContaining(secret);
    }

    @Test
    void refusesSomethingThatIsNotBase64WithoutShowingIt() {
        String secret = "this is not base64 but it is long enough to be a key!";
        assertThatThrownBy(() -> JwtKeys.of(secret, null, false))
                .isInstanceOf(InvalidJwtSecretException.class)
                .hasMessage("JWT_SECRET is not valid base64.")
                .hasNoCause();
    }

    @Test
    void checksThePreviousKeyToo() {
        assertThatThrownBy(() -> JwtKeys.of(randomKey(32), randomKey(8), false))
                .isInstanceOf(InvalidJwtSecretException.class)
                .hasMessageStartingWith("JWT_SECRET_PREVIOUS is too short");
    }

    @Test
    void keepsThePreviousKeyForChecking() {
        String previous = randomKey(32);
        JwtKeys keys = JwtKeys.of(randomKey(32), previous, false);
        assertThat(keys.verificationKeys().getKeys()).hasSize(2);
        String previousId = JwtKeys.of(previous, null, false).current().getKeyID();
        assertThat(keys.verificationKeys().getKeyByKeyId(previousId)).isNotNull();
        assertThat(keys.current().getKeyID()).isNotEqualTo(previousId).hasSize(16);
    }

    @Test
    void theKeyIdDependsOnlyOnTheKey() {
        String secret = randomKey(32);
        assertThat(JwtKeys.of(secret, null, false).current().getKeyID())
                .isEqualTo(JwtKeys.of(secret, null, false).current().getKeyID())
                .isNotEqualTo(JwtKeys.of(randomKey(32), null, false).current().getKeyID());
    }

    @Test
    void makesARandomKeyOnlyWhenAllowed(CapturedOutput output) {
        JwtKeys first = JwtKeys.of(null, null, true);
        JwtKeys second = JwtKeys.of("", null, true);
        assertThat(first.current().toByteArray()).hasSize(32);
        assertThat(first.current().getKeyID()).isNotEqualTo(second.current().getKeyID());
        assertThat(output)
                .contains("JWT_SECRET is not set: access tokens are signed with a random");

        String secret = randomKey(32);
        assertThat(JwtKeys.of(secret, null, true).current().toByteArray())
                .isEqualTo(Base64.getDecoder().decode(secret));
    }

    @Test
    void theStartErrorExplainsWhatToDo() {
        InvalidJwtSecretException cause = new InvalidJwtSecretException("JWT_SECRET is not set.");
        FailureAnalysis analysis =
                new InvalidJwtSecretFailureAnalyzer()
                        .analyze(new IllegalStateException("context", cause));
        assertThat(analysis.getDescription()).isEqualTo("JWT_SECRET is not set.");
        assertThat(analysis.getAction()).contains("openssl rand -base64 32");
    }
}
