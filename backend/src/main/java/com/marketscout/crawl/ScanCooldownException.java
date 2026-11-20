package com.marketscout.crawl;

public class ScanCooldownException extends RuntimeException {
    public ScanCooldownException(String message) {
        super(message);
    }
}
