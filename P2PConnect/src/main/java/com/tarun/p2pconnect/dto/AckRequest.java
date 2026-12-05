package com.tarun.p2pconnect.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Receiver's confirmation: "I got the file, and this is the SHA-256 I calculated." */
public record AckRequest(
        @NotBlank(message = "Checksum is required")
        @Pattern(regexp = "^[a-fA-F0-9]{64}$", message = "Checksum must be a SHA-256 hex string")
        String checksum
) {}
