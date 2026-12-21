package com.elitecloakroom.api.docs;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.media.UUIDSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The title of the API documentation, and the error format that every address shares. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("springdoc.api-docs.enabled")
class OpenApiConfiguration {

    private static final String PROBLEM = "Problem";

    @Bean
    OpenAPI openApi() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("Elite Cloak Room API")
                                .version("v1")
                                .description("Bookings, prices and accounts of Elite Cloak Room."))
                .components(
                        new Components()
                                .addSchemas(PROBLEM, problemSchema())
                                .addResponses(PROBLEM, problemResponse()));
    }

    @Bean
    OpenApiCustomizer errorResponses() {
        return api ->
                api.getPaths().values().stream()
                        .flatMap(path -> path.readOperations().stream())
                        .forEach(
                                operation ->
                                        operation
                                                .getResponses()
                                                .addApiResponse(
                                                        "default",
                                                        new ApiResponse().$ref(PROBLEM)));
    }

    private static ApiResponse problemResponse() {
        return new ApiResponse()
                .description("Any error, in the format of RFC 9457.")
                .content(
                        new Content()
                                .addMediaType(
                                        "application/problem+json",
                                        new MediaType().schema(new Schema<>().$ref(PROBLEM))));
    }

    private static Schema<?> problemSchema() {
        Schema<?> fieldProblem = new ObjectSchema();
        fieldProblem.addProperty("field", new StringSchema().example("email"));
        fieldProblem.addProperty("message", new StringSchema().example("must not be blank"));
        fieldProblem.setRequired(List.of("field", "message"));

        Schema<?> problem = new ObjectSchema();
        problem.addProperty("title", new StringSchema().example("Bad Request"));
        problem.addProperty("status", new IntegerSchema().example(400));
        problem.addProperty("detail", new StringSchema().example("The request is not valid."));
        problem.addProperty("instance", new StringSchema().format("uri"));
        problem.addProperty(
                "requestId",
                new UUIDSchema().description("Also in the X-Request-Id header and in the log."));
        problem.addProperty(
                "errors",
                new ArraySchema()
                        .items(fieldProblem)
                        .description("Only for values that did not pass validation."));
        problem.setRequired(List.of("title", "status", "detail", "instance", "requestId"));
        return problem;
    }
}
