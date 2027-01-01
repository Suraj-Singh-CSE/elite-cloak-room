package com.elitecloakroom.api.security;

import com.elitecloakroom.api.user.UserRole;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Issues and checks access tokens: JWTs signed with HS256, valid for 15 minutes.
 *
 * <p>Claims: {@code iss}, {@code aud}, {@code sub} (user ID), {@code sid} (session ID), {@code
 * role}, {@code jti} (random), {@code iat}, {@code nbf} and {@code exp}. The header has {@code typ:
 * at+jwt} (RFC 9068), so no other kind of JWT signed with the same key is accepted, and the {@code
 * kid} of the key.
 *
 * <p>A token is accepted only if it is signed with HS256 by the current or the previous key, has
 * every claim above, has our issuer and audience, and its times are right within the clock skew.
 * {@code alg: none} and every other algorithm are refused.
 */
public final class AccessTokens {

    /** The type in the header, from RFC 9068. */
    public static final String TYPE = "at+jwt";

    public static final String SESSION_ID = "sid";
    public static final String ROLE = "role";

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final String keyId;
    private final AuthProperties properties;
    private final Clock clock;

    public AccessTokens(JwtKeys keys, AuthProperties properties, Clock clock) {
        this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(keys.current())));
        this.decoder = decoder(keys, properties, clock);
        this.keyId = keys.current().getKeyID();
        this.properties = properties;
        this.clock = clock;
    }

    /** A signed token for one session of a user. */
    public AccessToken issue(UUID userId, UUID sessionId, UserRole role) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(role, "role");
        Instant now = clock.instant();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type(TYPE).keyId(keyId).build();
        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .issuer(properties.issuer())
                        .audience(List.of(properties.audience()))
                        .subject(userId.toString())
                        .claim(SESSION_ID, sessionId.toString())
                        .claim(ROLE, role.name())
                        .id(UUID.randomUUID().toString())
                        .issuedAt(now)
                        .notBefore(now)
                        .expiresAt(now.plus(properties.accessTokenLifetime()))
                        .build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AccessToken(value, properties.accessTokenLifetime());
    }

    /** Checks tokens for Spring Security. Throws a {@code JwtException} for a bad token. */
    public JwtDecoder decoder() {
        return decoder;
    }

    /** Turns a checked token into the user of the request. */
    Converter<Jwt, AccessTokenAuthentication> authenticationConverter() {
        return jwt ->
                new AccessTokenAuthentication(
                        new AuthenticatedUser(
                                UUID.fromString(jwt.getSubject()),
                                UUID.fromString(jwt.getClaimAsString(SESSION_ID)),
                                UserRole.valueOf(jwt.getClaimAsString(ROLE))));
    }

    private static JwtDecoder decoder(JwtKeys keys, AuthProperties properties, Clock clock) {
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSTypeVerifier(new DefaultJOSEObjectTypeVerifier<>(new JOSEObjectType(TYPE)));
        processor.setJWSKeySelector(
                new JWSVerificationKeySelector<>(
                        JWSAlgorithm.HS256, new ImmutableJWKSet<>(keys.verificationKeys())));
        // Times are checked below with our clock, not the one of Nimbus.
        processor.setJWTClaimsSetVerifier((claims, context) -> {});

        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
        decoder.setJwtValidator(validator(properties, clock));
        return decoder;
    }

    private static OAuth2TokenValidator<Jwt> validator(AuthProperties properties, Clock clock) {
        Duration skew = properties.clockSkew();
        JwtTimestampValidator times = new JwtTimestampValidator(skew);
        times.setClock(clock);
        times.setAllowEmptyExpiryClaim(false);
        times.setAllowEmptyNotBeforeClaim(false);
        return new DelegatingOAuth2TokenValidator<>(
                Arrays.asList(
                        new JwtTypeValidator(TYPE),
                        times,
                        // Spring's JwtIssuedAtValidator is for DPoP: it also refuses old tokens.
                        new JwtClaimValidator<Instant>(
                                JwtClaimNames.IAT,
                                issuedAt ->
                                        issuedAt != null
                                                && !issuedAt.isAfter(clock.instant().plus(skew))),
                        new JwtIssuerValidator(properties.issuer()),
                        new JwtAudienceValidator(properties.audience()),
                        new JwtClaimValidator<Object>(
                                JwtClaimNames.SUB, isText(AccessTokens::isUuid)),
                        new JwtClaimValidator<Object>(SESSION_ID, isText(AccessTokens::isUuid)),
                        new JwtClaimValidator<Object>(ROLE, isText(AccessTokens::isRole)),
                        new JwtClaimValidator<Object>(
                                JwtClaimNames.JTI, isText(text -> !text.isBlank()))));
    }

    private static Predicate<Object> isText(Predicate<String> test) {
        return value -> value instanceof String text && test.test(text);
    }

    /** Only the canonical form, as {@link UUID#toString()} writes it. */
    private static boolean isUuid(String text) {
        try {
            return UUID.fromString(text).toString().equals(text);
        } catch (IllegalArgumentException notUuid) {
            return false;
        }
    }

    private static boolean isRole(String text) {
        return Arrays.stream(UserRole.values()).anyMatch(role -> role.name().equals(text));
    }

    /**
     * A signed access token.
     *
     * @param value the JWT, for the {@code Authorization: Bearer} header
     * @param lifetime how long it is valid from now
     */
    public record AccessToken(String value, Duration lifetime) {

        /** Without the token. */
        @Override
        public String toString() {
            return "AccessToken[lifetime=" + lifetime + "]";
        }
    }
}
