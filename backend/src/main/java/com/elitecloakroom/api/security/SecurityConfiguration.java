package com.elitecloakroom.api.security;

import com.elitecloakroom.api.account.ForgotPasswordController;
import com.elitecloakroom.api.address.AddressController;
import com.elitecloakroom.api.auth.AuthController;
import com.elitecloakroom.api.auth.RefreshCookie;
import com.elitecloakroom.api.availability.AvailabilityController;
import com.elitecloakroom.api.booking.BookingController;
import com.elitecloakroom.api.health.HealthController;
import com.elitecloakroom.api.login.LoginController;
import com.elitecloakroom.api.payment.RazorpayWebhookController;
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
 * access token in {@code Authorization: Bearer}, except the health check, refresh and logout (which
 * use the refresh cookie instead), sign-up, login, "Forgot password" and Razorpay's webhook (which
 * is signed instead). Method security is on so that a rule such as {@code @PreAuthorize} is never
 * ignored without notice.
 *
 * <p>The payment addresses of a booking ({@code /api/v1/bookings/{id}/payments} and {@code
 * .../verify}) need the access token like every other address; nothing opens them here.
 *
 * <p>Every address under {@code /api/v1/auth} gets the refresh cookie from the browser or sets it,
 * so all of them are protected against CSRF: {@code OriginCheckFilter} and the CORS rule with
 * credentials cover the whole path, including the addresses that later parts add there.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfiguration {

    /**
     * Every address that the refresh cookie is sent to ({@code Path=/api/v1/auth}), or that sets
     * it: refresh, logout, sign-up, login, "log out on all devices" and "Forgot password". All are
     * protected against CSRF, whatever the method.
     */
    static final String COOKIE_PATHS = RefreshCookie.PATH + "/**";

    private static final RequestMatcher COOKIE_REQUESTS =
            PathPatternRequestMatcher.pathPattern(COOKIE_PATHS);

    /**
     * Addresses that anyone may call without an access token. An access token sent to them is
     * ignored: an old one that the website still sends must not stop a refresh, a logout, a
     * sign-up, a login or "Forgot password".
     */
    private static final RequestMatcher WITHOUT_ACCESS_TOKEN =
            new OrRequestMatcher(
                    post(AuthController.REFRESH),
                    post(AuthController.LOGOUT),
                    post(SignUpController.START),
                    post(SignUpController.RESEND),
                    post(SignUpController.VERIFY),
                    post(SignUpController.COMPLETE),
                    post(LoginController.PASSWORD),
                    post(LoginController.OTP_REQUEST),
                    post(LoginController.OTP_VERIFY),
                    post(ForgotPasswordController.REQUEST),
                    post(ForgotPasswordController.VERIFY),
                    post(ForgotPasswordController.RESET),
                    // Called by Razorpay's servers and checked by its signature. Not under
                    // /api/v1/auth, so no Origin check; CORS refuses it to every website below.
                    post(RazorpayWebhookController.PATH));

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
                                        .requestMatchers(WITHOUT_ACCESS_TOKEN)
                                        .permitAll()
                                        // The booking calendar: any logged-in user, never
                                        // anonymous (it would show how busy the business is).
                                        .requestMatchers(
                                                HttpMethod.GET, AvailabilityController.PATH)
                                        .authenticated()
                                        // Bookings and saved addresses (part 3.3): a logged-in
                                        // user, and each service reads only the caller's own.
                                        .requestMatchers(
                                                BookingController.BOOKINGS,
                                                BookingController.BOOKINGS + "/**",
                                                AddressController.ADDRESSES,
                                                AddressController.ADDRESSES + "/**")
                                        .authenticated()
                                        .anyRequest()
                                        .authenticated())
                .addFilterAfter(
                        new OriginCheckFilter(
                                COOKIE_REQUESTS, properties.webOrigins(), problemWriter),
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
     * Only the {@code Authorization} header, never a query parameter or a form field. The addresses
     * of {@link #WITHOUT_ACCESS_TOKEN} ignore it.
     */
    private static BearerTokenResolver bearerTokenResolver() {
        DefaultBearerTokenResolver header = new DefaultBearerTokenResolver();
        return request -> WITHOUT_ACCESS_TOKEN.matches(request) ? null : header.resolve(request);
    }

    private static RequestMatcher post(String path) {
        return PathPatternRequestMatcher.pathPattern(HttpMethod.POST, path);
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
     * exact addresses of {@code WEB_ORIGIN}. Credentials (the cookie) only under {@code
     * /api/v1/auth}, and only for {@code POST}. {@code Retry-After} is readable, for the timers of
     * the login pages. Razorpay's webhook allows no website at all: a server sends no {@code
     * Origin}, and a browser that does is refused with 403.
     */
    private CorsFilter corsFilter() {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(properties.webOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        cors.setExposedHeaders(List.of(RequestIdFilter.HEADER, HttpHeaders.RETRY_AFTER));
        cors.setMaxAge(Duration.ofHours(1));

        CorsConfiguration withCookie = new CorsConfiguration();
        withCookie.setAllowedOrigins(properties.webOrigins());
        withCookie.setAllowedMethods(List.of("POST"));
        // Authorization for "log out on all devices", which needs an access token too.
        withCookie.setAllowedHeaders(List.of(HttpHeaders.CONTENT_TYPE, HttpHeaders.AUTHORIZATION));
        withCookie.setExposedHeaders(List.of(RequestIdFilter.HEADER, HttpHeaders.RETRY_AFTER));
        withCookie.setAllowCredentials(true);
        withCookie.setMaxAge(Duration.ofHours(1));

        // The first pattern that matches wins.
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration(COOKIE_PATHS, withCookie);
        source.registerCorsConfiguration(RazorpayWebhookController.PATH, new CorsConfiguration());
        source.registerCorsConfiguration("/**", cors);
        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new ProblemCorsProcessor(problemWriter));
        return filter;
    }
}
