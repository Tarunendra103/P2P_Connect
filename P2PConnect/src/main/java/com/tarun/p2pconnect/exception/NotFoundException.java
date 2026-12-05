package com.tarun.p2pconnect.exception;

/** 404 - the thing does not exist */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
