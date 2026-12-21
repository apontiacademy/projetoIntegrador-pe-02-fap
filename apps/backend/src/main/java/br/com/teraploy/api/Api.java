package br.com.teraploy.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;

import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;
import java.util.*;

final class Api {
    static final String PREFIX = "/api/v1";
    static final String REQUEST_ID = "teraploy.requestId";
    static final String SESSION_HASH = "teraploy.sessionHash";

    private Api() {}

    record Actor(
            String id,
            String email,
            boolean admin,
            @JsonInclude(JsonInclude.Include.NON_NULL) String displayName) {}

    record Page<T>(List<T> items, String nextCursor) {}

    record Cursor(String id, int limit) {
        static Cursor of(String cursor, int limit) {
            if (limit < 1 || limit > 100) throw invalidInput();
            return new Cursor(cursor == null ? null : Api.id(cursor), limit);
        }
    }

    static class Problem extends RuntimeException {
        final int status;
        final String code;
        final Integer retryAfter;

        Problem(int status, String code, String detail, Integer retryAfter) {
            super(detail);
            this.status = status;
            this.code = code;
            this.retryAfter = retryAfter;
        }

        Map<String, Object> body(HttpServletRequest request) {
            return Map.of(
                    "code",
                    code,
                    "message",
                    getMessage(),
                    "requestId",
                    request.getAttribute(REQUEST_ID));
        }

        void write(HttpServletRequest request, HttpServletResponse response, ObjectMapper mapper)
                throws IOException {
            response.setStatus(status);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            if (retryAfter != null)
                response.setHeader(HttpHeaders.RETRY_AFTER, retryAfter.toString());
            mapper.writeValue(response.getOutputStream(), body(request));
        }
    }

    static Problem problem(int status, String code, String detail) {
        return new Problem(status, code, detail, null);
    }

    static Problem missing() {
        return problem(404, "NOT_FOUND", "Recurso não encontrado.");
    }

    static Problem invalidInput() {
        return problem(400, "INVALID_INPUT", "Dados inválidos para esta operação.");
    }

    static String id(String value) {
        if (value == null || !value.matches("(?i)[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}"))
            throw invalidInput();
        return value.toLowerCase(Locale.ROOT);
    }

    static String newId() {
        return UUID.randomUUID().toString();
    }

    static <T> Page<T> page(
            List<T> rows, Cursor cursor, java.util.function.Function<T, String> id) {
        var items = List.copyOf(rows.subList(0, Math.min(rows.size(), cursor.limit())));
        return new Page<>(items, rows.size() > cursor.limit() ? id.apply(items.getLast()) : null);
    }
}

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(Api.Problem.class)
    ResponseEntity<?> problem(Api.Problem failure, HttpServletRequest request) {
        var response = ResponseEntity.status(failure.status);
        if (failure.retryAfter != null)
            response.header(HttpHeaders.RETRY_AFTER, failure.retryAfter.toString());
        return response.body(failure.body(request));
    }

    @ExceptionHandler({
        MethodArgumentNotValidException.class,
        MethodArgumentTypeMismatchException.class,
        HttpMessageNotReadableException.class,
        ConstraintViolationException.class,
        MissingServletRequestParameterException.class
    })
    ResponseEntity<?> invalid(Exception ignored, HttpServletRequest request) {
        return problem(Api.invalidInput(), request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> conflict(Exception ignored, HttpServletRequest request) {
        return problem(
                Api.problem(409, "CONFLICT", "A operação conflita com os dados atuais."), request);
    }

    @ExceptionHandler({
        ErrorResponseException.class,
        NoResourceFoundException.class,
        HttpRequestMethodNotSupportedException.class,
        HttpMediaTypeException.class
    })
    ResponseEntity<?> web(Exception error, HttpServletRequest request) {
        int status = ((ErrorResponse) error).getStatusCode().value();
        return problem(
                status == 404
                        ? Api.missing()
                        : Api.problem(status, "HTTP_ERROR", "Solicitação inválida."),
                request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> internal(Exception error, HttpServletRequest request) {
        LoggerFactory.getLogger(getClass())
                .error(
                        "Falha interna {} ({})",
                        request.getAttribute(Api.REQUEST_ID),
                        error.getClass().getSimpleName());
        return problem(Api.problem(500, "INTERNAL_ERROR", "Erro interno."), request);
    }
}
