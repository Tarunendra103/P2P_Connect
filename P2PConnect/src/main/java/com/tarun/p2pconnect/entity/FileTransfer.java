package com.tarun.p2pconnect.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * One attempt to move one file from one sender to one receiver.
 * Tracks the status and how many bytes have arrived.
 */
@Entity
@Table(name = "file_transfers",
       indexes = @Index(name = "idx_transfers_status", columnList = "transfer_status"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FileTransfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "file_id", nullable = false)
    private FileMetadata file;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false)
    private User sender;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "receiver_id", nullable = false)
    private User receiver;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_method", nullable = false, length = 20)
    private DeliveryMethod method;

    @Enumerated(EnumType.STRING)
    @Column(name = "transfer_status", nullable = false, length = 20)
    private TransferStatus status;

    @Column(name = "transferred_bytes", nullable = false)
    private Long transferredBytes;

    @Column(name = "total_bytes", nullable = false)
    private Long totalBytes;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "started_at", nullable = false, updatable = false)
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    // Task 3: when an interrupted/failed transfer is retried, this points to the NEW transfer.
    // A transfer that was retried can never be delivered itself -> no duplicate deliveries.
    @Column(name = "retried_as_id")
    private Long retriedAsId;

    @PrePersist
    protected void onCreate() {
        this.startedAt = LocalDateTime.now();
        if (this.transferredBytes == null) {
            this.transferredBytes = 0L;
        }
    }
}
