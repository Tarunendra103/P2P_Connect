package com.tarun.p2pconnect.dto;

import jakarta.validation.constraints.NotBlank;

public record ContactRequestDto(
        @NotBlank(message = "Username is required") String username
) {}
