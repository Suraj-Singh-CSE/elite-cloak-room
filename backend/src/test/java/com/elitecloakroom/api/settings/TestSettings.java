package com.elitecloakroom.api.settings;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The settings of settings.json for tests of other packages, read exactly as the API reads them,
 * optionally with some values changed.
 */
public final class TestSettings {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Validator VALIDATOR;

    static {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            VALIDATOR = factory.getValidator();
        }
    }

    private TestSettings() {}

    /** The exact bytes of settings.json. */
    public static byte[] fileBytes() {
        try {
            return new ClassPathResource("settings.json").getContentAsByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** settings.json as the API reads it. */
    public static BusinessSettings current() {
        return BusinessSettingsReader.read(new ByteArrayResource(fileBytes()), VALIDATOR);
    }

    /**
     * settings.json with the override merged in: objects key by key, anything else (arrays too)
     * replaced. The result is checked like the real file.
     */
    public static BusinessSettings with(JsonNode override) {
        JsonNode merged = merge(MAPPER.readTree(fileBytes()), override);
        return BusinessSettingsReader.read(
                new ByteArrayResource(MAPPER.writeValueAsBytes(merged)), VALIDATOR);
    }

    /** The same, with the override written as nested maps. */
    public static BusinessSettings with(Map<String, ?> override) {
        JsonNode tree = MAPPER.valueToTree(override);
        return with(tree);
    }

    private static JsonNode merge(JsonNode base, JsonNode override) {
        if (!(base instanceof ObjectNode baseObject) || !override.isObject()) {
            return override;
        }
        ObjectNode merged = baseObject.deepCopy();
        for (Map.Entry<String, JsonNode> entry : override.properties()) {
            JsonNode current = merged.get(entry.getKey());
            merged.set(
                    entry.getKey(),
                    current == null ? entry.getValue() : merge(current, entry.getValue()));
        }
        return merged;
    }
}
