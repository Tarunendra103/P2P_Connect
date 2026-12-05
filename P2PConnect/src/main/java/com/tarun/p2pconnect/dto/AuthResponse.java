package com.tarun.p2pconnect.dto;

public record AuthResponse(
        String token,
        String tokenType,
        long expiresInMs,
        String username
) {}
