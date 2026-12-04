package com.officekind.quotes.config;

import com.adventsys.platform.dto.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Answers the caller's own mistakes as the caller's mistakes.
 *
 * <p>platform-core's {@code GlobalExceptionHandler} ends in a {@code catch}-all on
 * {@code Exception}, which is what makes it safe for the controllers to catch nothing — but it
 * also beats Spring MVC's own resolvers, which would have answered 400, 404, 405 or 415 for these.
 * Registering that handler therefore turned every malformed request into
 * {@code 500 INTERNAL_ERROR}: a typo in a URL, a truncated JSON body and a database that had
 * fallen over all read the same to the CRM UI and to whatever is watching the error rate. Ordered
 * ahead of it so the specific answers win, the way crm-api's {@code DisconnectedClientAdvice}
 * does for client disconnects.
 *
 * <p>The messages name what was wrong with the request and nothing else — no exception text, which
 * for a body-parsing failure would quote the body back.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class BadRequestAdvice {

    /** A path variable or query parameter that is not the type the endpoint takes. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> typeMismatch(MethodArgumentTypeMismatchException e) {
        return bad("BAD_PARAMETER", "'" + e.getName() + "' is not a valid value for this endpoint");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> missingParameter(MissingServletRequestParameterException e) {
        return bad("MISSING_PARAMETER", "'" + e.getParameterName() + "' is required");
    }

    /** Malformed, empty or unparseable request body. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> unreadableBody(HttpMessageNotReadableException e) {
        log.debug("Unreadable request body: {}", e.getMessage());
        return bad("MALFORMED_BODY", "The request body could not be read as JSON");
    }

    /** No endpoint at this path. A 404 so a typo does not look like an outage. */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> noEndpoint(NoResourceFoundException e) {
        return status(HttpStatus.NOT_FOUND, "NOT_FOUND", "No endpoint for this path");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> wrongMethod(HttpRequestMethodNotSupportedException e) {
        return status(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED",
                e.getMethod() + " is not supported on this path");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> wrongContentType(HttpMediaTypeNotSupportedException e) {
        return status(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
                "This endpoint takes application/json");
    }

    /**
     * Something the request asked for is refused by the database's own rules — in practice,
     * deleting a clause a terms template still uses. That is the caller running into a real
     * constraint, not a fault, so it is a 409 with a reason rather than
     * {@code 500 INTERNAL_ERROR}. The constraint name and the SQL stay in the log; the caller
     * gets something a person can read.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> constraintViolation(DataIntegrityViolationException e) {
        log.warn("Refused by a database constraint: {}", e.getMostSpecificCause().getMessage());
        return status(HttpStatus.CONFLICT, "IN_USE",
                "This is still referenced by something else and cannot be changed or removed");
    }

    private static ResponseEntity<ApiResponse<Void>> bad(String code, String message) {
        return status(HttpStatus.BAD_REQUEST, code, message);
    }

    /**
     * Note the argument order. {@code ApiResponse.error(a, b)} builds
     * {@code ApiError.of(b, a)} — so the <em>message</em> goes first and the code second, however
     * it reads. Getting it the wrong way round produces a perfectly valid response with the code
     * and the message swapped, which is why this is the only place that calls it.
     */
    private static ResponseEntity<ApiResponse<Void>> status(HttpStatus httpStatus,
                                                            String code,
                                                            String message) {
        return ResponseEntity.status(httpStatus).body(ApiResponse.error(message, code));
    }
}
