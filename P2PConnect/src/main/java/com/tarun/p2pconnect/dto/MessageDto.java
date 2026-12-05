package com.tarun.p2pconnect.dto;

import com.tarun.p2pconnect.entity.MessageStatus;

import java.time.LocalDateTime;

public record MessageDto(
        Long id,
        String from,
        String to,
        String content,
        MessageStatus status,
        LocalDateTime createdAt
) {}
