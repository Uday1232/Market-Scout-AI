package com.marketscout.tenancy;

public class CannotDeleteLastAdminException extends RuntimeException {
    public CannotDeleteLastAdminException(String message) {
        super(message);
    }
}
