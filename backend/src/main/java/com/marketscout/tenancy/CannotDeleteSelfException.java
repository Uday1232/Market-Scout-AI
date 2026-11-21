package com.marketscout.tenancy;

public class CannotDeleteSelfException extends RuntimeException {
    public CannotDeleteSelfException(String message) {
        super(message);
    }
}
