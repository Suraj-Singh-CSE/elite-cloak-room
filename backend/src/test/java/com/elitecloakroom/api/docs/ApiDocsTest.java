package com.elitecloakroom.api.docs;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** ApiSecurityTest checks that the documentation is closed without the dev profile. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class ApiDocsTest {

    @Autowired private MockMvc mvc;

    @Test
    void showsSwaggerUi() throws Exception {
        mvc.perform(get("/api/docs")).andExpect(redirectedUrl("/api/swagger-ui/index.html"));
        mvc.perform(get("/api/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(
                        header().string(
                                        "Content-Security-Policy",
                                        "default-src 'none'; script-src 'self';"
                                                + " style-src 'self' 'unsafe-inline';"
                                                + " img-src 'self' data:; connect-src 'self';"
                                                + " frame-ancestors 'none'; base-uri 'none';"
                                                + " form-action 'none'"))
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test
    void describesTheApiAndItsErrors() throws Exception {
        String health = "$.paths['/api/v1/health'].get.responses";
        mvc.perform(get("/api/openapi"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Elite Cloak Room API"))
                .andExpect(jsonPath("$.info.version").value("v1"))
                // Presence, not a count: parts built at the same time each add their own paths.
                .andExpect(jsonPath("$.paths['/api/v1/health']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/refresh'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/logout'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login/password'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login/otp/request'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login/otp/verify'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/logout-all'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/me'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/sign-up/start'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/sign-up/resend'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/sign-up/verify'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/sign-up/complete'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/account/password'].post").exists())
                .andExpect(
                        jsonPath("$.paths['/api/v1/auth/password/forgot/request'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/password/forgot/verify'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/password/forgot/reset'].post").exists())
                .andExpect(
                        jsonPath(health + ".default.$ref").value("#/components/responses/Problem"))
                .andExpect(jsonPath("$.components.schemas.Problem.properties.requestId").exists());
    }

    @Test
    void opensNothingElse() throws Exception {
        mvc.perform(get("/unknown")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/openapi")).andExpect(status().isUnauthorized());
    }
}
