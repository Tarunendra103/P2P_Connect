package com.tarun.p2pconnect.entity;

public enum TransferStatus {
    INITIATED,     // transfer request created, peers are connecting
    IN_PROGRESS,   // the DataChannel is open and bytes are flowing
    INTERRUPTED,   // sender or receiver disconnected before the end
    DELIVERED,     // receiver got every byte AND the SHA-256 checksum matched
    FAILED;        // checksum mismatch, connection failure, ...

    /** Final = nothing more can happen to this transfer. */
    public boolean isFinal() {
        return this == DELIVERED || this == FAILED;
    }
}
