package com.tarun.p2pconnect.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Sent by the sender BEFORE any file bytes move: only the file's description. */
public record InitiateTransferRequest(
        @NotBlank(message = "Receiver is required")
        String receiver,

        @NotBlank(message = "File name is required")
        @Size(max = 255, message = "File name too long")
        String fileName,

        @NotNull(message = "File size is required")
        @Positive(message = "File cannot be empty")
        Long fileSize,

        @Size(max = 150)
        String contentType,

        @NotBlank(message = "Checksum is required")
        @Pattern(regexp = "^[a-fA-F0-9]{64}$", message = "Checksum must be a SHA-256 hex string")
        String checksum
) {}
