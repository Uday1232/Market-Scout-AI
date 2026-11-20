package com.marketscout.crawl;

public class CrawlException extends RuntimeException {

    private final String errorCode;

    public CrawlException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public CrawlException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
