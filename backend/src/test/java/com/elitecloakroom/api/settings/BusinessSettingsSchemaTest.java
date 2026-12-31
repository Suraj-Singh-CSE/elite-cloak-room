package com.elitecloakroom.api.settings;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.RecordComponent;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Walks through settings.schema.json and the records together. Fails when a name, a type, a limit
 * or "may be null" differs, so a change of the schema cannot be forgotten here.
 */
class BusinessSettingsSchemaTest {

    private static final Set<String> KNOWN_RULES =
            Set.of(
                    "$ref",
                    "additionalProperties",
                    "const",
                    "description",
                    "enum",
                    "examples",
                    "items",
                    "maximum",
                    "minItems",
                    "minLength",
                    "minimum",
                    "pattern",
                    "properties",
                    "required",
                    "type");

    private static JsonNode schema;

    @BeforeAll
    static void readSchema() throws IOException {
        try (var file = new ClassPathResource("settings.schema.json").getInputStream()) {
            schema = JsonMapper.shared().readTree(file);
        }
    }

    @Test
    void recordsMatchTheSchema() {
        compareObject("settings", schema, BusinessSettings.class);
    }

    private static void compareObject(String path, JsonNode node, Class<?> type) {
        assertThat(type.isRecord()).as(path).isTrue();
        assertThat(node.get("additionalProperties").asBoolean()).as(path).isFalse();

        // Only for editors. The records ignore it.
        Set<String> names = new LinkedHashSet<>(node.get("properties").propertyNames());
        names.remove("$schema");
        Set<String> required = strings(node.get("required"));
        required.remove("$schema");
        assertThat(required).as(path + ": required").isEqualTo(names);

        RecordComponent[] components = type.getRecordComponents();
        assertThat(Arrays.stream(components).map(RecordComponent::getName))
                .as(path)
                .containsExactlyInAnyOrderElementsOf(names);
        for (RecordComponent component : components) {
            compareValue(
                    path + "." + component.getName(),
                    node.get("properties").get(component.getName()),
                    component.getAnnotatedType());
        }
    }

    private static void compareValue(String path, JsonNode node, AnnotatedType annotated) {
        JsonNode rules = node.has("$ref") ? definition(node) : node;
        assertThat(KNOWN_RULES).as(path).containsAll(node.propertyNames());
        assertThat(KNOWN_RULES).as(path).containsAll(rules.propertyNames());

        Class<?> type = rawType(annotated);
        Set<String> types = strings(rules.path("type"));
        boolean nullable = types.remove("null");
        assertThat(
                        !type.isPrimitive()
                                && !annotated.isAnnotationPresent(NotNull.class)
                                && !annotated.isAnnotationPresent(NotEmpty.class))
                .as(path + ": may be null")
                .isEqualTo(nullable);

        if (rules.has("enum")) {
            assertThat(enumNames(type)).as(path).isEqualTo(strings(rules.get("enum")));
        } else if (rules.has("const")) {
            String only =
                    type == ZoneId.class
                            ? BusinessSettings.Business.TIME_ZONE
                            : String.join(",", enumNames(type));
            assertThat(only).as(path).isEqualTo(rules.get("const").asString());
        } else {
            compareType(path, rules, types.iterator().next(), type, annotated);
        }
    }

    private static void compareType(
            String path, JsonNode rules, String name, Class<?> type, AnnotatedType annotated) {
        switch (name) {
            case "object" -> {
                assertThat(annotated.isAnnotationPresent(Valid.class))
                        .as(path + ": @Valid")
                        .isTrue();
                compareObject(path, rules, type);
            }
            case "array" -> {
                assertThat(type).as(path).isEqualTo(List.class);
                assertThat(annotated.isAnnotationPresent(NotEmpty.class))
                        .as(path + ": minItems")
                        .isEqualTo(rules.path("minItems").asInt(0) == 1);
                compareValue(
                        path + "[]",
                        rules.get("items"),
                        ((AnnotatedParameterizedType) annotated)
                                .getAnnotatedActualTypeArguments()[0]);
            }
            case "boolean" -> assertThat(type).as(path).isEqualTo(boolean.class);
            case "integer" -> {
                boolean money = path.endsWith("Paise");
                assertThat(type)
                        .as(path)
                        .isIn(
                                money
                                        ? List.of(long.class, Long.class)
                                        : List.of(int.class, Integer.class));
                Min min = annotated.getAnnotation(Min.class);
                Max max = annotated.getAnnotation(Max.class);
                assertThat(min == null ? null : min.value())
                        .as(path + ": minimum")
                        .isEqualTo(number(rules, "minimum"));
                assertThat(max == null ? null : max.value())
                        .as(path + ": maximum")
                        .isEqualTo(number(rules, "maximum"));
            }
            case "string" -> compareString(path, rules, type, annotated);
            default -> throw new AssertionError(path + ": unknown type " + name);
        }
    }

    private static void compareString(
            String path, JsonNode rules, Class<?> type, AnnotatedType annotated) {
        String pattern = rules.path("pattern").asString(null);
        if (type == LocalTime.class) {
            assertThat(pattern).as(path).isEqualTo("^([01]\\d|2[0-3]):[0-5]\\d$");
            return;
        }
        assertThat(type).as(path).isEqualTo(String.class);
        Pattern expected = annotated.getAnnotation(Pattern.class);
        assertThat(expected == null ? null : expected.regexp())
                .as(path + ": pattern")
                .isEqualTo(pattern);
        Size size = annotated.getAnnotation(Size.class);
        assertThat(size == null ? 0 : size.min())
                .as(path + ": minLength")
                .isEqualTo(rules.path("minLength").asInt(0));
    }

    private static JsonNode definition(JsonNode node) {
        String name = node.get("$ref").asString().substring("#/$defs/".length());
        return schema.get("$defs").get(name);
    }

    private static Class<?> rawType(AnnotatedType annotated) {
        return annotated instanceof AnnotatedParameterizedType
                ? List.class
                : (Class<?>) annotated.getType();
    }

    private static Set<String> enumNames(Class<?> type) {
        Set<String> names = new LinkedHashSet<>();
        for (Object constant : type.getEnumConstants()) {
            String name = ((Enum<?>) constant).name();
            try {
                JsonProperty json = type.getField(name).getAnnotation(JsonProperty.class);
                names.add(json == null ? name : json.value());
            } catch (NoSuchFieldException exception) {
                throw new AssertionError(exception);
            }
        }
        return names;
    }

    private static Long number(JsonNode rules, String name) {
        return rules.has(name) ? rules.get(name).asLong() : null;
    }

    /** One text or a list of texts. */
    private static Set<String> strings(JsonNode node) {
        Set<String> values = new LinkedHashSet<>();
        if (node.isString()) {
            values.add(node.asString());
        }
        node.values().forEach(value -> values.add(value.asString()));
        return values;
    }
}
