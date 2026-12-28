package com.riskledger.sec;

public class SecUnavailableException extends RuntimeException {
    public SecUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
