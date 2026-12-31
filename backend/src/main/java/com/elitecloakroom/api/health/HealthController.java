package com.elitecloakroom.api.health;

import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Health")
public class HealthController {

    public static final String PATH = "/api/v1/health";

    /** Says only that the API answers. Anyone can read it, so it never gets versions or details. */
    @GetMapping(PATH)
    public Health health() {
        return new Health("UP");
    }

    public record Health(String status) {}
}
