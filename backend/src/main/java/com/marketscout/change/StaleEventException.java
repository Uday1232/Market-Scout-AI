package com.marketscout.change;

public class StaleEventException extends RuntimeException {
    public StaleEventException(String message) {
        super(message);
    }
}
