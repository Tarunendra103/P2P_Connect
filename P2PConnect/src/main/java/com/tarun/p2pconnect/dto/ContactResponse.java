package com.tarun.p2pconnect.dto;

import com.tarun.p2pconnect.entity.ContactStatus;

import java.time.LocalDateTime;

public record ContactResponse(
        Long contactId,
        String username,        // the OTHER person (not me)
        ContactStatus status,
        boolean online,         // only meaningful for ACCEPTED contacts
        LocalDateTime createdAt
) {}
