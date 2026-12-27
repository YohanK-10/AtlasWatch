package com.atlasmind.atlaswatch.exceptions;

import com.atlasmind.atlaswatch.config.AuthCookieFactory;
import com.atlasmind.atlaswatch.dto.response.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.extern.slf4j.Slf4j;
import java.sql.SQLException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.View;

@RestControllerAdvice
@Builder
@Slf4j
public class GlobalExceptionHandler {
    private final View error;

    @ExceptionHandler(VerificationException.class)
    public ResponseEntity<ErrorResponse> handleVerificationException(VerificationException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(TooManyAttemptsException.class)
    public ResponseEntity<ErrorResponse> handleTooManyAttempts(TooManyAttemptsException ex) {
        return buildResponse(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
    }

    @ExceptionHandler(ServiceUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleServiceUnavailable(ServiceUnavailableException ex) {
        return buildResponse(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
    }

    @ExceptionHandler(WeakPasswordException.class)
    public ResponseEntity<ErrorResponse> handleWeakPasswordException(WeakPasswordException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> badCredentials(BadCredentialsException ex) {
        return buildResponse(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler(RefreshTokenNotFoundException.class)
    public ResponseEntity<?> handleRefreshTokenNotFound(
            RefreshTokenNotFoundException ex,
            HttpServletRequest request
    ) {
        return buildResponseWithClearedCookies(HttpStatus.UNAUTHORIZED, ex.getMessage(), request);
    }

    @ExceptionHandler(ValidationOfRefreshTokenException.class)
    public ResponseEntity<?> handleInvalidToken(
            ValidationOfRefreshTokenException ex,
            HttpServletRequest request
    ) {
        return buildResponseWithClearedCookies(HttpStatus.UNAUTHORIZED, ex.getMessage(), request);
    }

    @ExceptionHandler(DisabledException.class)
    public ResponseEntity<ErrorResponse> handleDisabledException(DisabledException ex) {
        return buildResponse(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleResourceNotFoundException(ResourceNotFoundException ex) {
        return buildResponse(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(UsernameNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleUsernameNotFoundException(UsernameNotFoundException ex) {
        return buildResponse(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ResponseEntity<ErrorResponse> handleDuplicateResource(DuplicateResourceException ex) {
        return buildResponse(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDeniedException(AccessDeniedException ex) {
        return buildResponse(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgument(IllegalArgumentException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, extractValidationMessage(ex.getBindingResult().getFieldError()));
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ErrorResponse> handleBindException(BindException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, extractValidationMessage(ex.getBindingResult().getFieldError()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ErrorResponse> handleUnreadableRequest(Exception ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "The request contains something we can't read.");
    }

    /** Two clicks deleted the same thing, and the other one won. */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleAlreadyChanged(ObjectOptimisticLockingFailureException ex) {
        return buildResponse(HttpStatus.NOT_FOUND, "This was already changed or removed.");
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse> handleDatabaseError(DataAccessException ex) {
        String sqlState = NestedExceptionUtils.getMostSpecificCause(ex) instanceof SQLException sql
                ? sql.getSQLState() : null;
        // Services check for duplicates first. Two requests at the same moment can both pass
        // that check, and then the database refuses the second one.
        if ("23505".equals(sqlState)) {
            return buildResponse(HttpStatus.CONFLICT, "This was already saved.");
        }
        if ("22021".equals(sqlState)) {
            return buildResponse(HttpStatus.BAD_REQUEST, "The text contains a character we can't store.");
        }
        return handleExceptions(ex);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleExceptions(Exception ex) {
        // Spring's own errors know their status, such as 404 for an unknown address.
        if (ex instanceof org.springframework.web.ErrorResponse known && known.getStatusCode().is4xxClientError()) {
            HttpStatus status = HttpStatus.valueOf(known.getStatusCode().value());
            return buildResponse(status, status.getReasonPhrase());
        }
        log.error("Unhandled exception while processing request", ex);
        return buildResponse(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred. Please try again later."
        );
    }

    private ResponseEntity<ErrorResponse> buildResponse(HttpStatus status, String errorMessage) {
        ErrorResponse response = ErrorResponse.builder()
                .status(status.value())
                .timeStamp(LocalDateTime.now())
                .error(status.getReasonPhrase())
                .message(errorMessage)
                .build();
        return ResponseEntity.status(status).body(response);
    }

    public ResponseEntity<ErrorResponse> buildResponseWithClearedCookies(
            HttpStatus status,
            String errorMessage,
            HttpServletRequest request
    ) {
        ErrorResponse response = ErrorResponse.builder()
                .status(status.value())
                .error(status.getReasonPhrase())
                .message(errorMessage)
                .timeStamp(LocalDateTime.now())
                .build();

        ResponseCookie clearJwt = AuthCookieFactory.clearHttpOnlyCookie(request, "jwt");
        ResponseCookie clearRefresh = AuthCookieFactory.clearHttpOnlyCookie(request, "refreshToken");

        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, clearJwt.toString(), clearRefresh.toString())
                .body(response);
    }

    private String extractValidationMessage(org.springframework.validation.FieldError fieldError) {
        if (fieldError == null || fieldError.getDefaultMessage() == null || fieldError.getDefaultMessage().isBlank()) {
            return "The request contains invalid parameters.";
        }
        return fieldError.getDefaultMessage();
    }
}

