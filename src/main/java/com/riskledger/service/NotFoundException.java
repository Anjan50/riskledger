package com.riskledger.service;

public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }

    public static NotFoundException company(long id) {
        return new NotFoundException("Company " + id + " does not exist.");
    }
}
