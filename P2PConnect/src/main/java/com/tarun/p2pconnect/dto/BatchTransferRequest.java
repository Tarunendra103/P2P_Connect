package com.tarun.p2pconnect.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Task 4: one file, one or more recipients. Only the file's description - never its bytes. */
public record BatchTransferRequest(
        @NotEmpty(message = "Choose at least one recipient")
        @Size(max = 20, message = "At most 20 recipients at once")
        List<@NotBlank String> receivers,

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
