package com.elitecloakroom.api.settings;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.io.Resource;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

/** Reads settings.json and accepts exactly what its schema accepts. */
final class BusinessSettingsReader {

    /** Stricter than the mapper for requests: a price must never be guessed or left out. */
    private static final JsonMapper MAPPER =
            JsonMapper.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(
                            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                            DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                            DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                            DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                    .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                    .withCoercionConfig(
                            LogicalType.Textual,
                            text ->
                                    text.setCoercion(
                                                    CoercionInputShape.Integer, CoercionAction.Fail)
                                            .setCoercion(
                                                    CoercionInputShape.Float, CoercionAction.Fail)
                                            .setCoercion(
                                                    CoercionInputShape.Boolean,
                                                    CoercionAction.Fail))
                    .build();

    private BusinessSettingsReader() {}

    static BusinessSettings read(Resource file, Validator validator) {
        BusinessSettings settings = parse(file);
        Set<ConstraintViolation<BusinessSettings>> violations = validator.validate(settings);
        if (!violations.isEmpty()) {
            String mistakes =
                    violations.stream()
                            .map(mistake -> mistake.getPropertyPath() + ": " + mistake.getMessage())
                            .sorted()
                            .collect(Collectors.joining("; "));
            throw new InvalidSettingsException("settings.json is not valid. " + mistakes, null);
        }
        return settings;
    }

    private static BusinessSettings parse(Resource file) {
        try (InputStream content = file.getInputStream()) {
            BusinessSettings settings = MAPPER.readValue(content, BusinessSettings.class);
            if (settings == null) {
                throw new InvalidSettingsException("settings.json contains only null.", null);
            }
            return settings;
        } catch (JacksonException exception) {
            throw new InvalidSettingsException(
                    "settings.json is not valid. " + describe(exception), exception);
        } catch (IOException exception) {
            throw new InvalidSettingsException("settings.json cannot be read.", exception);
        }
    }

    private static String describe(JacksonException exception) {
        String place = exception instanceof DatabindException invalid ? path(invalid) + ": " : "";
        return place + exception.getOriginalMessage() + " (line " + line(exception) + ")";
    }

    private static int line(JacksonException exception) {
        return exception.getLocation() == null ? 0 : exception.getLocation().getLineNr();
    }

    private static String path(DatabindException exception) {
        return exception.getPath().stream()
                .map(
                        step ->
                                step.getPropertyName() == null
                                        ? "[" + step.getIndex() + "]"
                                        : "." + step.getPropertyName())
                .collect(Collectors.joining())
                .replaceFirst("^\\.", "");
    }
}
