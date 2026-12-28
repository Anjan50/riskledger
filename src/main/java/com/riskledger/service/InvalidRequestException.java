package com.riskledger.service;

/** The request is well-formed but cannot be carried out as asked. */
public class InvalidRequestException extends RuntimeException {
    public InvalidRequestException(String message) {
        super(message);
    }
}
