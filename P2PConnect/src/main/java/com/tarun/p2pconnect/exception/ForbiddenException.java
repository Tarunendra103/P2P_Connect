package com.tarun.p2pconnect.exception;

/** 403 - we know who you are, but you are not allowed */
public class ForbiddenException extends RuntimeException {
    public ForbiddenException(String message) {
        super(message);
    }
}
