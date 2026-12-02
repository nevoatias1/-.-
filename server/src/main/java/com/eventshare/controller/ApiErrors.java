package com.eventshare.controller;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class ApiErrors extends ResponseEntityExceptionHandler {
    public record ErrorBody(String message) {}

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ErrorBody> invalidMultipart() {
        return ResponseEntity.badRequest().body(new ErrorBody("invalid multipart request"));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ErrorBody> persistenceFailure() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(new ErrorBody("request failed"));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        String message = ex instanceof ResponseStatusException failure && failure.getReason() != null
                ? failure.getReason()
                : switch (status.value()) {
                    case 400 -> "invalid request";
                    case 401 -> "authentication required";
                    case 403 -> "access denied";
                    case 404 -> "not found";
                    case 413 -> "file is too large";
                    case 415 -> "unsupported media type";
                    default -> "request failed";
                };
        return super.handleExceptionInternal(ex, new ErrorBody(message), headers, status, request);
    }
}
