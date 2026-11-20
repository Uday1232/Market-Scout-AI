package com.marketscout.fetch;

public class TooManyRedirectsException extends FetchException {
    public TooManyRedirectsException(String message) {
        super(message);
    }
}
