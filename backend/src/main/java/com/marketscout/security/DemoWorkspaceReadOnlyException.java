package com.marketscout.security;

public class DemoWorkspaceReadOnlyException extends RuntimeException {
    public DemoWorkspaceReadOnlyException(String message) {
        super(message);
    }
}
