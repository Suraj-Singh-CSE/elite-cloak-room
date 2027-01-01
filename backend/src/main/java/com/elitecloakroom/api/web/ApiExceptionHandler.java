package com.elitecloakroom.api.web;

import com.elitecloakroom.api.user.InvalidPhoneNumberException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns every exception from a controller into the same kind of answer. */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    static final String INVALID_PHONE = "Enter a valid 10-digit Indian mobile number.";

    /** One value that did not pass validation. */
    record FieldProblem(String field, String message) {}

    /** Passed on to Spring Security, which decides between 401 and 403. */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    void passOn(RuntimeException exception) {
        throw exception;
    }

    /**
     * A phone number that is not an Indian mobile number, from {@code PhoneNumber.parse} anywhere.
     * 400 with a fixed text and {@code reason: invalid-phone}: the number that was sent is never
     * repeated.
     */
    @ExceptionHandler
    ResponseEntity<Object> handleInvalidPhone(
            InvalidPhoneNumberException exception, WebRequest request) {
        ProblemDetail problem =
                Problems.create(HttpStatus.BAD_REQUEST, ((ServletWebRequest) request).getRequest());
        problem.setDetail(INVALID_PHONE);
        problem.setProperty("reason", ErrorReason.INVALID_PHONE.key());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return super.handleExceptionInternal(
                exception, problem, headers, HttpStatus.BAD_REQUEST, request);
    }

    /**
     * An expected refusal ({@link ApiRefusal}): its status, reason, fixed detail and properties.
     * Not logged as an error: it is an answer, not a failure.
     */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> handleRefusal(ApiRefusal refused, WebRequest request) {
        return Problems.answer(refused, ((ServletWebRequest) request).getRequest());
    }

    @ExceptionHandler
    ResponseEntity<Object> handleUnexpected(Exception exception, WebRequest request) {
        return handleExceptionInternal(
                exception, null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception exception,
            Object body,
            HttpHeaders headers,
            HttpStatusCode statusCode,
            WebRequest request) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        if (status.is5xxServerError()) {
            log.error("Request failed", exception);
        }

        ProblemDetail problem = Problems.create(status, ((ServletWebRequest) request).getRequest());
        List<FieldProblem> errors = fieldProblems(exception);
        if (!errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }

        // Keeps headers such as Allow. A fixed content type works for every Accept header.
        HttpHeaders problemHeaders = new HttpHeaders();
        problemHeaders.putAll(headers);
        problemHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return super.handleExceptionInternal(exception, problem, problemHeaders, status, request);
    }

    private static List<FieldProblem> fieldProblems(Exception exception) {
        List<FieldProblem> problems = new ArrayList<>();
        if (exception instanceof BindingResult invalidBody) {
            for (ObjectError error : invalidBody.getAllErrors()) {
                problems.add(fieldProblem(error.getObjectName(), error));
            }
        } else if (exception instanceof HandlerMethodValidationException invalid
                && !invalid.isForReturnValue()) {
            for (ParameterValidationResult result : invalid.getParameterValidationResults()) {
                String parameter = result.getMethodParameter().getParameterName();
                for (MessageSourceResolvable error : result.getResolvableErrors()) {
                    problems.add(fieldProblem(parameter, error));
                }
            }
        }
        return problems;
    }

    private static FieldProblem fieldProblem(String name, MessageSourceResolvable error) {
        if (error instanceof FieldError field) {
            // The message of a value with the wrong type has class names in it.
            String message = field.isBindingFailure() ? "is not valid" : field.getDefaultMessage();
            return new FieldProblem(field.getField(), message);
        }
        return new FieldProblem(name, error.getDefaultMessage());
    }
}
