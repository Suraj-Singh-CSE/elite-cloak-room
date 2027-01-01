package com.elitecloakroom.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.elitecloakroom.api.MutableClock;
import com.elitecloakroom.api.security.AccessTokens.AccessToken;
import com.elitecloakroom.api.user.UserRole;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;

class AccessTokensTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
    private static final UUID USER = UUID.randomUUID();
    private static final UUID SESSION = UUID.randomUUID();

    private final String secret = JwtKeysTest.randomKey(32);
    private final JwtKeys keys = JwtKeys.of(secret, null, false);
    private final MutableClock clock = new MutableClock(NOW);
    private final AccessTokens tokens = new AccessTokens(keys, TestAuthProperties.create(), clock);

    @Test
    void issuesATokenWithEveryClaim() throws Exception {
        AccessToken token = tokens.issue(USER, SESSION, UserRole.STAFF);
        assertThat(token.lifetime()).isEqualTo(Duration.ofMinutes(15));
        assertThat(token.toString()).doesNotContain(token.value());

        SignedJWT parsed = SignedJWT.parse(token.value());
        assertThat(parsed.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.HS256);
        assertThat(parsed.getHeader().getType()).isEqualTo(new JOSEObjectType("at+jwt"));
        assertThat(parsed.getHeader().getKeyID()).isEqualTo(keys.current().getKeyID());

        Jwt jwt = tokens.decoder().decode(token.value());
        assertThat(jwt.getSubject()).isEqualTo(USER.toString());
        assertThat(jwt.getClaimAsString("sid")).isEqualTo(SESSION.toString());
        assertThat(jwt.getClaimAsString("role")).isEqualTo("STAFF");
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(TestAuthProperties.ISSUER);
        assertThat(jwt.getAudience()).containsExactly(TestAuthProperties.AUDIENCE);
        assertThat(jwt.getIssuedAt()).isEqualTo(NOW);
        assertThat(jwt.getNotBefore()).isEqualTo(NOW);
        assertThat(jwt.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(UUID.fromString(jwt.getId())).isNotNull();
        assertThat(jwt.getClaims().keySet())
                .containsExactlyInAnyOrder(
                        "iss", "aud", "sub", "sid", "role", "jti", "iat", "nbf", "exp");
        assertThat(
                        tokens.decoder()
                                .decode(tokens.issue(USER, SESSION, UserRole.STAFF).value())
                                .getId())
                .isNotEqualTo(jwt.getId());
    }

    @Test
    void turnsATokenIntoTheUserOfTheRequest() {
        Jwt jwt = tokens.decoder().decode(tokens.issue(USER, SESSION, UserRole.ADMIN).value());
        AccessTokenAuthentication authentication = tokens.authenticationConverter().convert(jwt);
        assertThat(authentication.getPrincipal())
                .isEqualTo(new AuthenticatedUser(USER, SESSION, UserRole.ADMIN));
        assertThat(authentication.getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_ADMIN");
        assertThat(authentication.getCredentials()).isNull();
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getName()).isEqualTo(USER.toString());
    }

    @Test
    void expiresAfter15MinutesAndTheClockSkew() {
        String token = tokens.issue(USER, SESSION, UserRole.STUDENT).value();
        clock.advance(Duration.ofMinutes(15).plusSeconds(30));
        assertThat(tokens.decoder().decode(token)).isNotNull();
        clock.advance(Duration.ofSeconds(1));
        assertRefused(token);
    }

    @Test
    void isNotValidBeforeItWasIssued() {
        String token = tokens.issue(USER, SESSION, UserRole.STUDENT).value();
        clock.set(NOW.minusSeconds(30));
        assertThat(tokens.decoder().decode(token)).isNotNull();
        clock.set(NOW.minusSeconds(31));
        assertRefused(token);
    }

    @Test
    void refusesATokenOfAnotherKey() {
        AccessTokens other =
                new AccessTokens(
                        JwtKeys.of(JwtKeysTest.randomKey(32), null, false),
                        TestAuthProperties.create(),
                        clock);
        assertRefused(other.issue(USER, SESSION, UserRole.STUDENT).value());
        // The same key ID as ours, but signed with another key.
        assertRefused(sign(JwtKeysTest.randomKey(32), keys.current().getKeyID(), claims(b -> {})));
    }

    @Test
    void acceptsTokensOfThePreviousKeyAfterAChange() {
        String oldToken = tokens.issue(USER, SESSION, UserRole.STUDENT).value();
        JwtKeys changed = JwtKeys.of(JwtKeysTest.randomKey(32), secret, false);
        AccessTokens after = new AccessTokens(changed, TestAuthProperties.create(), clock);

        assertThat(after.decoder().decode(oldToken).getSubject()).isEqualTo(USER.toString());
        assertThat(tokens.decoder().decode(oldToken)).isNotNull();
        String newToken = after.issue(USER, SESSION, UserRole.STUDENT).value();
        assertRefused(newToken);
        assertThat(after.decoder().decode(newToken)).isNotNull();

        AccessTokens withoutPrevious =
                new AccessTokens(
                        JwtKeys.of(
                                Base64.getEncoder().encodeToString(changed.current().toByteArray()),
                                null,
                                false),
                        TestAuthProperties.create(),
                        clock);
        assertThatThrownBy(() -> withoutPrevious.decoder().decode(oldToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void acceptsATokenThatWeSignedOurselves() {
        // Shows that the helpers below make valid tokens, so the tests that follow fail for the
        // reason they name.
        assertThat(tokens.decoder().decode(sign(claims(b -> {}))).getSubject())
                .isEqualTo(USER.toString());
    }

    @Test
    void refusesAnotherIssuerOrAudience() {
        assertRefused(sign(claims(b -> b.issuer("someone-else"))));
        assertRefused(sign(claims(b -> b.audience("another-app"))));
        assertRefused(sign(claims(b -> b.audience(List.of()))));
    }

    @Test
    void refusesMissingOrBadClaims() {
        assertRefused(sign(claims(b -> b.subject(null))));
        assertRefused(sign(claims(b -> b.subject("not-a-uuid"))));
        assertRefused(sign(claims(b -> b.subject(USER.toString().toUpperCase()))));
        assertRefused(sign(claims(b -> b.claim("sid", null))));
        assertRefused(sign(claims(b -> b.claim("sid", 42))));
        assertRefused(sign(claims(b -> b.claim("role", "ROOT"))));
        assertRefused(sign(claims(b -> b.claim("role", null))));
        assertRefused(sign(claims(b -> b.jwtID(null))));
        assertRefused(sign(claims(b -> b.expirationTime(null))));
        assertRefused(sign(claims(b -> b.notBeforeTime(null))));
        assertRefused(sign(claims(b -> b.issueTime(null))));
        assertRefused(sign(claims(b -> b.issueTime(Date.from(NOW.plus(Duration.ofMinutes(5)))))));
    }

    @Test
    void refusesOtherTypesOfJwt() throws Exception {
        JWSHeader plainJwt =
                new JWSHeader.Builder(JWSAlgorithm.HS256)
                        .type(JOSEObjectType.JWT)
                        .keyID(keys.current().getKeyID())
                        .build();
        assertRefused(sign(plainJwt, secret, claims(b -> {})));
        JWSHeader noType =
                new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(keys.current().getKeyID()).build();
        assertRefused(sign(noType, secret, claims(b -> {})));
    }

    @Test
    void refusesOtherAlgorithms() throws Exception {
        assertRefused(new PlainJWT(claims(b -> {})).serialize());

        // alg "none" with our header and a signature part left empty.
        String header =
                base64(
                        "{\"alg\":\"none\",\"typ\":\"at+jwt\",\"kid\":\""
                                + keys.current().getKeyID()
                                + "\"}");
        String payload = sign(claims(b -> {})).split("\\.")[1];
        assertRefused(header + "." + payload + ".");

        JWSHeader hs512 =
                new JWSHeader.Builder(JWSAlgorithm.HS512)
                        .type(new JOSEObjectType("at+jwt"))
                        .keyID(keys.current().getKeyID())
                        .build();
        String longSecret = JwtKeysTest.randomKey(64);
        assertRefused(sign(hs512, longSecret, claims(b -> {})));
    }

    @Test
    void refusesAChangedToken() {
        String token = tokens.issue(USER, SESSION, UserRole.STUDENT).value();
        String[] parts = token.split("\\.");

        String adminPayload =
                new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                        .replace("\"STUDENT\"", "\"ADMIN\"");
        assertRefused(parts[0] + "." + base64(adminPayload) + "." + parts[2]);

        char last = parts[2].charAt(parts[2].length() - 1);
        String otherSignature =
                parts[2].substring(0, parts[2].length() - 1) + (last == 'A' ? 'Q' : 'A');
        assertRefused(parts[0] + "." + parts[1] + "." + otherSignature);
        assertRefused(parts[0] + "." + parts[1]);
        assertRefused("not a token");
        assertRefused("");
    }

    private void assertRefused(String token) {
        assertThatThrownBy(() -> tokens.decoder().decode(token)).isInstanceOf(JwtException.class);
    }

    private JWTClaimsSet claims(Consumer<JWTClaimsSet.Builder> change) {
        JWTClaimsSet.Builder builder =
                new JWTClaimsSet.Builder()
                        .issuer(TestAuthProperties.ISSUER)
                        .audience(TestAuthProperties.AUDIENCE)
                        .subject(USER.toString())
                        .claim("sid", SESSION.toString())
                        .claim("role", "STUDENT")
                        .jwtID(UUID.randomUUID().toString())
                        .issueTime(Date.from(NOW))
                        .notBeforeTime(Date.from(NOW))
                        .expirationTime(Date.from(NOW.plus(Duration.ofMinutes(15))));
        change.accept(builder);
        return builder.build();
    }

    private String sign(JWTClaimsSet claims) {
        return sign(secret, keys.current().getKeyID(), claims);
    }

    private static String sign(String key, String keyId, JWTClaimsSet claims) {
        JWSHeader header =
                new JWSHeader.Builder(JWSAlgorithm.HS256)
                        .type(new JOSEObjectType("at+jwt"))
                        .keyID(keyId)
                        .build();
        return sign(header, key, claims);
    }

    private static String sign(JWSHeader header, String key, JWTClaimsSet claims) {
        try {
            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new MACSigner(Base64.getDecoder().decode(key)));
            return jwt.serialize();
        } catch (com.nimbusds.jose.JOSEException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String base64(String json) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
