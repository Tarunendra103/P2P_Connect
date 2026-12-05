package com.tarun.p2pconnect.dto;

import jakarta.validation.constraints.Size;

public record FailRequest(
        @Size(max = 255) String reason
) {}
