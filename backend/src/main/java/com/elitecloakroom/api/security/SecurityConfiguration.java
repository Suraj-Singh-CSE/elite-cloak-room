package com.elitecloakroom.api.security;

import com.elitecloakroom.api.account.ForgotPasswordController;
import com.elitecloakroom.api.auth.AuthController;
import com.elitecloakroom.api.health.HealthController;
import com.elitecloakroom.api.signup.SignUpController;
import com.elitecloakroom.api.web.ApiProperties;
import com.elitecloakroom.api.web.ProblemWriter;
import com.elitecloakroom.api.web.RequestBodyLimitFilter;
import com.elitecloakroom.api.web.RequestIdFilter;
import com.elitecloakroom.api.web.SecurityHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * Everything is closed unless it is opened here. Every address under {@code /api} needs a valid
 * access token in {@code Authorization: Bearer}, except the health check, the addresses that use
 * the refresh cookie instead, the sign-up addresses and "Forgot password". Method security is on so
 * that a rule such as {@code @PreAuthorize} is never ignored without notice.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfiguration {

    /**
     * Refresh and logout read the refresh cookie, and the last step of sign-up sets it, so they are
     * protected against CSRF. The other sign-up steps are treated the same, for one rule.
     */
    private static final RequestMatcher COOKIE_REQUESTS =
            new OrRequestMatcher(
                    PathPatternRequestMatcher.pathPattern(AuthController.REFRESH),
                    PathPatternRequestMatcher.pathPattern(AuthController.LOGOUT),
                    PathPatternRequestMatcher.pathPattern(SignUpController.ALL));

    /**
     * Public addresses of the website without an access token: "Forgot password". Like the cookie
     * addresses, they get the Origin check (part 2.4 widens it to every POST under {@code
     * /api/v1/auth/**}) and ignore an {@code Authorization} header.
     */
    private static final RequestMatcher PUBLIC_AUTH_REQUESTS =
            PathPatternRequestMatcher.withDefaults()
                    .matcher(HttpMethod.POST, ForgotPasswordController.BASE + "/**");

    /** Every address that gets the Origin check. */
    private static final RequestMatcher ORIGIN_CHECKED_REQUESTS =
            new OrRequestMatcher(COOKIE_REQUESTS, PUBLIC_AUTH_REQUESTS);

    private final ApiProperties properties;
    private final ProblemWriter problemWriter;
    private final AccessTokens accessTokens;

    SecurityConfiguration(
            ApiProperties properties, ProblemWriter problemWriter, AccessTokens accessTokens) {
        this.properties = properties;
        this.problemWriter = problemWriter;
        this.accessTokens = accessTokens;
    }

    /** Exists only when the documentation is switched on, which only the dev profile does. */
    @Bean
    @Order(1)
    @ConditionalOnBooleanProperty("springdoc.api-docs.enabled")
    SecurityFilterChain docsSecurity(HttpSecurity http) {
        return common(http, SecurityHeaders.DOCS_POLICY)
                .securityMatcher("/api/docs", "/api/swagger-ui/**", "/api/openapi/**")
                .authorizeHttpRequests(
                        requests ->
                                requests.requestMatchers(HttpMethod.GET)
                                        .permitAll()
                                        .anyRequest()
                                        .denyAll())
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain apiSecurity(HttpSecurity http) {
        return common(http, SecurityHeaders.API_POLICY)
                .authorizeHttpRequests(
                        requests ->
                                requests.requestMatchers(HttpMethod.GET, HealthController.PATH)
                                        .permitAll()
                                        .requestMatchers(HttpMethod.HEAD, HealthController.PATH)
                                        .permitAll()
                                        .requestMatchers(HttpMethod.POST, AuthController.REFRESH)
                                        .permitAll()
                                        .requestMatchers(HttpMethod.POST, AuthController.LOGOUT)
                                        .permitAll()
                                        // Sign-up (part 2.3).
                                        .requestMatchers(
                                                HttpMethod.POST,
                                                SignUpController.START,
                                                SignUpController.RESEND,
                                                SignUpController.VERIFY,
                                                SignUpController.COMPLETE)
                                        .permitAll()
                                        // Forgot password (part 2.5).
                                        .requestMatchers(PUBLIC_AUTH_REQUESTS)
                                        .permitAll()
                                        .anyRequest()
                                        .authenticated())
                .addFilterAfter(
                        new OriginCheckFilter(
                                ORIGIN_CHECKED_REQUESTS, properties.webOrigins(), problemWriter),
                        CorsFilter.class)
                .oauth2ResourceServer(
                        resourceServer ->
                                resourceServer
                                        .bearerTokenResolver(bearerTokenResolver())
                                        .authenticationEntryPoint(this::answerNotLoggedIn)
                                        .accessDeniedHandler(this::answerNotAllowed)
                                        .jwt(
                                                jwt ->
                                                        jwt.decoder(accessTokens.decoder())
                                                                .jwtAuthenticationConverter(
                                                                        accessTokens
                                                                                .authenticationConverter())))
                .build();
    }

    /**
     * Only the {@code Authorization} header, never a query parameter or a form field. Refresh,
     * logout, sign-up and "Forgot password" ignore it: an old access token that the website still
     * sends must not stop them.
     */
    private static BearerTokenResolver bearerTokenResolver() {
        DefaultBearerTokenResolver header = new DefaultBearerTokenResolver();
        return request -> ORIGIN_CHECKED_REQUESTS.matches(request) ? null : header.resolve(request);
    }

    /** Requests that Spring Security refuses before the filter chains, such as odd addresses. */
    @Bean
    RequestRejectedHandler requestRejectedHandler() {
        return (request, response, exception) ->
                problemWriter.write(request, response, HttpStatus.BAD_REQUEST);
    }

    private HttpSecurity common(HttpSecurity http, String contentSecurityPolicy) {
        return http.sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // The access token is sent in the Authorization header, which another website
                // cannot make a browser send. The one cookie that logs in, the refresh cookie, is
                // protected by OriginCheckFilter and SameSite=Strict. See "CSRF" in
                // docs/security.md.
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .headers(
                        headers ->
                                headers.defaultsDisabled()
                                        .addHeaderWriter(
                                                SecurityHeaders.create(
                                                        contentSecurityPolicy, properties.hsts())))
                .addFilter(corsFilter())
                .addFilterAfter(
                        new RequestBodyLimitFilter(properties.maxRequestBody(), problemWriter),
                        CorsFilter.class)
                .exceptionHandling(
                        exceptions ->
                                exceptions
                                        .authenticationEntryPoint(this::answerNotLoggedIn)
                                        .accessDeniedHandler(this::answerNotAllowed));
    }

    private void answerNotLoggedIn(
            HttpServletRequest request, HttpServletResponse response, AuthenticationException cause)
            throws IOException {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        problemWriter.write(request, response, HttpStatus.UNAUTHORIZED);
    }

    private void answerNotAllowed(
            HttpServletRequest request, HttpServletResponse response, AccessDeniedException cause)
            throws IOException {
        problemWriter.write(request, response, HttpStatus.FORBIDDEN);
    }

    /**
     * Not a bean, because Spring Boot would then run it a second time outside the chain. Only the
     * exact addresses of {@code WEB_ORIGIN}. Credentials (the cookie) only for refresh, logout and
     * sign-up. Sign-up may also show {@code Retry-After}, for the timer of "Resend".
     */
    private CorsFilter corsFilter() {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(properties.webOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        cors.setExposedHeaders(List.of(RequestIdFilter.HEADER));
        cors.setMaxAge(Duration.ofHours(1));

        CorsConfiguration withCookie = new CorsConfiguration();
        withCookie.setAllowedOrigins(properties.webOrigins());
        withCookie.setAllowedMethods(List.of("POST"));
        withCookie.setAllowedHeaders(List.of(HttpHeaders.CONTENT_TYPE));
        withCookie.setExposedHeaders(List.of(RequestIdFilter.HEADER));
        withCookie.setAllowCredentials(true);
        withCookie.setMaxAge(Duration.ofHours(1));

        CorsConfiguration signUp = new CorsConfiguration(withCookie);
        signUp.setExposedHeaders(List.of(RequestIdFilter.HEADER, HttpHeaders.RETRY_AFTER));

        // The first pattern that matches wins.
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration(AuthController.REFRESH, withCookie);
        source.registerCorsConfiguration(AuthController.LOGOUT, withCookie);
        source.registerCorsConfiguration(SignUpController.ALL, signUp);
        source.registerCorsConfiguration("/**", cors);
        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new ProblemCorsProcessor(problemWriter));
        return filter;
    }
}
