package com.tarun.p2pconnect.dto;

import java.time.LocalDateTime;

public record UserResponse (
        Long id,
        String username,
        String email,
        LocalDateTime createdAt
){}
