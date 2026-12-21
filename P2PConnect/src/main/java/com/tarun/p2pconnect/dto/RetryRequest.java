package com.tarun.p2pconnect.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Task 3: the sender proves it still has the SAME file by sending its SHA-256 again. */
public record RetryRequest(
        @NotBlank(message = "Checksum is required")
        @Pattern(regexp = "^[a-fA-F0-9]{64}$", message = "Checksum must be a SHA-256 hex string")
        String checksum
) {}
