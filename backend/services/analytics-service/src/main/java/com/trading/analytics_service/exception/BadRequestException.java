package com.trading.analytics_service.exception;

/** Input we refuse: answered as 400 by ApiExceptionHandler. */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
