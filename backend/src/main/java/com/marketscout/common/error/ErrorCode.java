package com.marketscout.common.error;

public enum ErrorCode {
    INTERNAL_ERROR("INTERNAL_ERROR"),
    BAD_REQUEST("BAD_REQUEST"),
    NOT_FOUND("NOT_FOUND"),
    UNAUTHORIZED("UNAUTHORIZED"),
    FORBIDDEN("FORBIDDEN"),
    VALIDATION_FAILED("VALIDATION_FAILED"),
    URL_BLOCKED("URL_BLOCKED"),
    RATE_LIMITED("RATE_LIMITED");

    private final String code;

    ErrorCode(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
