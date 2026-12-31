package com.elitecloakroom.api.security;

import com.elitecloakroom.api.health.HealthController;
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
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * Everything is closed unless it is opened here. Method security is on so that a rule such as
 * {@code @PreAuthorize} is never ignored without notice.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfiguration {

    private final ApiProperties properties;
    private final ProblemWriter problemWriter;

    SecurityConfiguration(ApiProperties properties, ProblemWriter problemWriter) {
        this.properties = properties;
        this.problemWriter = problemWriter;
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
                                        .anyRequest()
                                        .authenticated())
                .build();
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
                // Safe while no cookie logs a user in. See "CSRF" in docs/security.md before
                // adding the refresh token cookie.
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

    /** Not a bean, because Spring Boot would then run it a second time outside the chain. */
    private CorsFilter corsFilter() {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(properties.webOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        cors.setExposedHeaders(List.of(RequestIdFilter.HEADER));
        cors.setMaxAge(Duration.ofHours(1));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new ProblemCorsProcessor(problemWriter));
        return filter;
    }
}
