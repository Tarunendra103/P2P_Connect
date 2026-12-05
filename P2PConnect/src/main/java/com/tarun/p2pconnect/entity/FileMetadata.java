package com.tarun.p2pconnect.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Information ABOUT a file - never the file itself.
 * For direct WebRTC transfers s3ObjectKey stays NULL: the bytes never touch the server.
 * For offline receivers the file sits TEMPORARILY in S3 under s3ObjectKey, and is deleted
 * once every receiver has it (storageDeletedAt records when).
 */
@Entity
@Table(name = "files")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FileMetadata {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false)
    private User sender;

    @Column(name = "original_filename", nullable = false)
    private String originalFilename;

    @Column(name = "file_size", nullable = false)
    private Long fileSize;

    @Column(name = "content_type", length = 150)
    private String contentType;

    @Column(name = "s3_object_key", length = 512)
    private String s3ObjectKey;      // NULL for WebRTC transfers

    @Column(nullable = false, length = 64)
    private String checksum;         // SHA-256 as 64 hex characters

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;        // S3 files: deleted after this time if not delivered

    @Column(name = "storage_deleted_at")
    private LocalDateTime storageDeletedAt; // S3 files: when the object was removed from storage

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
    }
}
