package com.tarun.p2pconnect.dto;

import com.tarun.p2pconnect.entity.DeliveryMethod;
import com.tarun.p2pconnect.entity.TransferStatus;

import java.time.LocalDateTime;

public record TransferDto(
        Long id,
        String from,
        String to,
        String fileName,
        long fileSize,
        String contentType,
        String checksum,
        DeliveryMethod method,
        TransferStatus status,
        long transferredBytes,
        String failureReason,
        LocalDateTime createdAt,
        LocalDateTime completedAt,
        Long retriedAsId,         // Task 3: set when this transfer was retried as a new one
        String uploadUrl          // only for S3 transfers, only in the sender's first response
) {}
