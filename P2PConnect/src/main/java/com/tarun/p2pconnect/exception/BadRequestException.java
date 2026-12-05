package com.tarun.p2pconnect.exception;

/** 400 - the request makes no sense */
public class BadRequestException extends RuntimeException {
    public BadRequestException(String message) {
        super(message);
    }
}
