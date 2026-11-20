package com.marketscout.fetch;

public class FetchTimeoutException extends FetchException {
    public FetchTimeoutException(String message) {
        super(message);
    }

    public FetchTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
