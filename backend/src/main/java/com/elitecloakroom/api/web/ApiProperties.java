package com.elitecloakroom.api.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of this server, from application.yaml.
 *
 * @param webOrigins addresses of websites whose scripts may call the API
 * @param maxRequestBody largest request body
 * @param hsts whether browsers are told to use HTTPS only
 */
@Validated
@ConfigurationProperties("app")
public record ApiProperties(
        List<@Pattern(regexp = ORIGIN, message = ORIGIN_HELP) String> webOrigins,
        @NotNull DataSize maxRequestBody,
        boolean hsts) {

    private static final String ORIGIN =
            "(https://[a-z0-9-]+(\\.[a-z0-9-]+)*|http://(localhost|127\\.0\\.0\\.1))(:\\d{1,5})?";

    private static final String ORIGIN_HELP =
            "WEB_ORIGIN must be a list of exact addresses such as https://example.com, separated by"
                    + " commas, without *, a path or a slash at the end. http is only for localhost";

    public ApiProperties {
        webOrigins = webOrigins == null ? List.of() : List.copyOf(webOrigins);
    }
}
