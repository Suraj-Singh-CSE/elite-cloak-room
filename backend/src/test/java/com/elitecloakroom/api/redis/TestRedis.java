package com.elitecloakroom.api.redis;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;

/**
 * The Redis of the tests, and the server secret. Every Spring test gets them through {@link
 * TestRedisContextCustomizerFactory}, before any other setting, so the Redis of your own computer
 * is never used by accident.
 *
 * <ul>
 *   <li>By default, Testcontainers starts the image of compose.yaml in Docker, with a random
 *       password, once for all tests.
 *   <li>If {@code TEST_REDIS_URL} is set ({@code redis://127.0.0.1:6379/0}, no password in it),
 *       that server is used instead, with {@code TEST_REDIS_PASSWORD}. For computers without
 *       Docker. The tests use only keys that start with {@value #PREFIX} and delete only those.
 * </ul>
 */
public final class TestRedis {

    /** The same image as compose.yaml. Change both together. */
    static final String IMAGE = "redis:8.12.2-trixie";

    static final String URL = "TEST_REDIS_URL";

    /** The key prefix of the tests. Nothing else is ever deleted. */
    public static final String PREFIX = "ecr-test:";

    /** Only for the tests. */
    static final String PEPPER = "test-pepper-0123456789abcdef0123456789abcdef";

    private static Map<String, Object> properties;

    private TestRedis() {}

    static synchronized Map<String, Object> properties() {
        if (properties == null) {
            String url = System.getenv(URL);
            Map<String, Object> redis =
                    url == null || url.isBlank() ? startContainer() : fromEnvironment(url);
            properties =
                    Map.of(
                            "spring.data.redis.host", redis.get("host"),
                            "spring.data.redis.port", redis.get("port"),
                            "spring.data.redis.password", redis.get("password"),
                            "spring.data.redis.database", redis.get("database"),
                            "app.redis.key-prefix", PREFIX,
                            "app.pepper", PEPPER);
        }
        return properties;
    }

    /** Commands for a Redis that cannot be reached, with the client settings of the API. */
    public record Unreachable(RedisCommands commands, LettuceConnectionFactory factory)
            implements AutoCloseable {

        @Override
        public void close() {
            factory.destroy();
        }
    }

    /** Port 1 of this computer, where nothing listens. */
    public static Unreachable unreachable() {
        RedisStandaloneConfiguration server = new RedisStandaloneConfiguration("127.0.0.1", 1);
        server.setPassword("unused");
        LettuceConnectionFactory factory =
                new LettuceConnectionFactory(
                        server,
                        LettuceClientConfiguration.builder()
                                .commandTimeout(Duration.ofSeconds(1))
                                .build());
        factory.afterPropertiesSet();
        factory.start();
        return new Unreachable(
                new RedisCommands(new StringRedisTemplate(factory), PREFIX), factory);
    }

    /** Deletes the keys of the tests, and only those. */
    public static void deleteTestKeys(StringRedisTemplate redis) {
        Set<String> keys = new java.util.HashSet<>();
        try (var cursor =
                redis.scan(ScanOptions.scanOptions().match(PREFIX + "*").count(1000).build())) {
            cursor.forEachRemaining(keys::add);
        }
        if (!keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    private static Map<String, Object> fromEnvironment(String url) {
        URI uri = URI.create(url);
        if (!"redis".equals(uri.getScheme()) || uri.getHost() == null || uri.getPort() < 0) {
            throw new IllegalStateException(URL + " must look like redis://127.0.0.1:6379/0");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalStateException(
                    "Put the password in TEST_REDIS_PASSWORD, not in " + URL);
        }
        String path = uri.getPath() == null ? "" : uri.getPath().replace("/", "");
        String password = System.getenv("TEST_REDIS_PASSWORD");
        return Map.of(
                "host",
                uri.getHost(),
                "port",
                Integer.toString(uri.getPort()),
                "password",
                password == null ? "" : password,
                "database",
                path.isEmpty() ? "0" : path);
    }

    @SuppressWarnings("resource") // Runs until the tests end; Testcontainers then removes it.
    private static Map<String, Object> startContainer() {
        byte[] random = new byte[24];
        new SecureRandom().nextBytes(random);
        String password = HexFormat.of().formatHex(random);
        GenericContainer<?> container =
                new GenericContainer<>(IMAGE)
                        .withExposedPorts(6379)
                        .withCommand("redis-server", "--requirepass", password, "--save", "");
        container.start();
        return Map.of(
                "host",
                container.getHost(),
                "port",
                Integer.toString(container.getMappedPort(6379)),
                "password",
                password,
                "database",
                "0");
    }
}
