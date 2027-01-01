package com.elitecloakroom.api.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.elitecloakroom.api.redis.TestRedis;
import com.elitecloakroom.api.secret.Pepper;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What a client sees when an address needs Redis and Redis is down. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(RedisDownAnswerTest.TestController.class)
class RedisDownAnswerTest {

    private static final TestRedis.Unreachable DOWN = TestRedis.unreachable();

    @Autowired private MockMvc mvc;
    @Autowired private JsonMapper jsonMapper;

    /** Exists only in tests: an address with a rate limit, with Redis down. */
    @RestController
    static class TestController {

        private final RateLimiter limiter;

        TestController(Pepper pepper) {
            this.limiter = new RateLimiter(DOWN.commands(), pepper);
        }

        @GetMapping("/api/v1/test/limited")
        String limited() {
            RateLimitDecision decision = limiter.check("test", "s", 5, Duration.ofHours(1));
            return decision.allowed() ? "allowed" : "refused";
        }
    }

    @AfterAll
    static void close() {
        DOWN.close();
    }

    @Test
    void answers503AndNeverSkipsTheLimit() throws Exception {
        MockHttpServletResponse response =
                mvc.perform(get("/api/v1/test/limited").with(user("student")))
                        .andReturn()
                        .getResponse();

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        JsonNode problem = jsonMapper.readTree(response.getContentAsString());
        assertThat(problem.get("detail").asString())
                .isEqualTo("This is not available right now. Try again in a minute.");
        assertThat(response.getContentAsString())
                .doesNotContain("allowed", "edis", "ettuce", "127.0.0.1", "xception");
    }
}
