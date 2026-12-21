package com.elitecloakroom.api.web;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.web.header.HeaderWriter;
import org.springframework.security.web.header.writers.CacheControlHeadersWriter;
import org.springframework.security.web.header.writers.CompositeHeaderWriter;
import org.springframework.security.web.header.writers.ContentSecurityPolicyHeaderWriter;
import org.springframework.security.web.header.writers.HstsHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.XContentTypeOptionsHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter.XFrameOptionsMode;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;

/** The security headers of every answer. */
public final class SecurityHeaders {

    /** An API answer is data. A browser that shows it as a page must not load or run anything. */
    public static final String API_POLICY =
            "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    /** Swagger UI has its scripts in files. It adds a few styles and small images inline. */
    public static final String DOCS_POLICY =
            "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline';"
                    + " img-src 'self' data:; connect-src 'self';"
                    + " frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    private SecurityHeaders() {}

    public static HeaderWriter create(String contentSecurityPolicy, boolean hsts) {
        List<HeaderWriter> writers =
                new ArrayList<>(
                        List.of(
                                new XContentTypeOptionsHeaderWriter(),
                                new XFrameOptionsHeaderWriter(XFrameOptionsMode.DENY),
                                new ReferrerPolicyHeaderWriter(ReferrerPolicy.NO_REFERRER),
                                new ContentSecurityPolicyHeaderWriter(contentSecurityPolicy),
                                new CacheControlHeadersWriter()));
        if (hsts) {
            // HTTPS ends at the proxy, so every request looks like plain HTTP from here.
            // Browsers ignore the header when it does not arrive over HTTPS.
            writers.add(
                    new HstsHeaderWriter(
                            AnyRequestMatcher.INSTANCE, Duration.ofDays(365).toSeconds(), false));
        }
        return new CompositeHeaderWriter(writers);
    }
}
