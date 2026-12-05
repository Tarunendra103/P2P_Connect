package com.tarun.p2pconnect.entity;

public enum TransferStatus {
    INITIATED,     // transfer request created
    UPLOADING,     // S3: the sender is uploading the file to cloud storage
    IN_PROGRESS,   // WebRTC: the DataChannel is open and bytes are flowing
    PENDING,       // S3: file is safely in storage, waiting for the offline receiver
    INTERRUPTED,   // sender or receiver disconnected before the end
    DELIVERED,     // receiver got the file AND the SHA-256 checksum matched
    FAILED,        // checksum mismatch, connection failure, upload failure...
    EXPIRED;       // S3: receiver didn't come back before the retention period ended

    /** Final = nothing more can happen to this transfer. */
    public boolean isFinal() {
        return this == DELIVERED || this == FAILED || this == EXPIRED;
    }
}
