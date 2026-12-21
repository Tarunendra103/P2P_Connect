package com.tarun.p2pconnect.service;

import com.tarun.p2pconnect.dto.BatchTransferRequest;
import com.tarun.p2pconnect.dto.BatchTransferResponse;
import com.tarun.p2pconnect.dto.DownloadUrlResponse;
import com.tarun.p2pconnect.dto.InitiateTransferRequest;
import com.tarun.p2pconnect.dto.TransferDto;
import com.tarun.p2pconnect.entity.*;
import com.tarun.p2pconnect.exception.BadRequestException;
import com.tarun.p2pconnect.exception.ConflictException;
import com.tarun.p2pconnect.exception.ForbiddenException;
import com.tarun.p2pconnect.exception.NotFoundException;
import com.tarun.p2pconnect.repository.ContactRepository;
import com.tarun.p2pconnect.repository.FileMetadataRepository;
import com.tarun.p2pconnect.repository.FileTransferRepository;
import com.tarun.p2pconnect.repository.UserRepository;
import com.tarun.p2pconnect.storage.CloudStorageService;
import com.tarun.p2pconnect.storage.StorageCleanupService;
import com.tarun.p2pconnect.websocket.PresenceService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Manages file transfers - the "intelligent delivery" part of the project.
 *
 *   Receiver ONLINE  -> WEBRTC: bytes go browser -> browser. The server only sees metadata.
 *   Receiver OFFLINE -> S3:     sender's browser uploads to cloud storage with a signed link,
 *                               receiver downloads it later, then the stored copy is deleted.
 *
 * In both cases the file bytes never pass through this Spring Boot server.
 *
 * Task 3: interrupted transfers are never DELIVERED and can be retried (falling back to S3 if needed).
 * Task 4: one file can go to many receivers; each gets its own transfer record and status.
 */
@Service
public class TransferService {

    private static final List<TransferStatus> ACTIVE =
            List.of(TransferStatus.INITIATED, TransferStatus.IN_PROGRESS, TransferStatus.UPLOADING);

    private final FileMetadataRepository fileRepository;
    private final FileTransferRepository transferRepository;
    private final UserRepository userRepository;
    private final ContactRepository contactRepository;
    private final PresenceService presenceService;
    private final CloudStorageService storage;
    private final StorageCleanupService storageCleanup;
    private final long retentionHours;

    public TransferService(FileMetadataRepository fileRepository,
                           FileTransferRepository transferRepository,
                           UserRepository userRepository,
                           ContactRepository contactRepository,
                           PresenceService presenceService,
                           CloudStorageService storage,
                           StorageCleanupService storageCleanup,
                           @Value("${files.retention-hours:168}") long retentionHours) {
        this.fileRepository = fileRepository;
        this.transferRepository = transferRepository;
        this.userRepository = userRepository;
        this.contactRepository = contactRepository;
        this.presenceService = presenceService;
        this.storage = storage;
        this.storageCleanup = storageCleanup;
        this.retentionHours = retentionHours;
    }

    // ==================================================================
    // 1. Sender announces a file to ONE receiver (kept for the single-chat flow)
    // ==================================================================
    @Transactional
    public TransferDto initiate(String senderUsername, InitiateTransferRequest req) {
        BatchTransferResponse result = initiateBatch(senderUsername, new BatchTransferRequest(
                List.of(req.receiver()), req.fileName(), req.fileSize(), req.contentType(), req.checksum()));
        TransferDto t = result.transfers().get(0);
        return t.method() == DeliveryMethod.S3 ? withUploadUrl(t, result.uploadUrl()) : t;
    }

    // ==================================================================
    // 1b. Task 4: one file -> many receivers. Each receiver is handled on its own:
    //     online  -> its own WebRTC transfer
    //     offline -> an S3 transfer, and ALL offline receivers share ONE stored copy
    // ==================================================================
    @Transactional
    public BatchTransferResponse initiateBatch(String senderUsername, BatchTransferRequest req) {
        User sender = getUser(senderUsername);

        // Clean the list: trim names, drop duplicates (case-insensitive), keep the order
        Map<String, String> unique = new LinkedHashMap<>();
        for (String name : req.receivers()) {
            if (name != null && !name.isBlank()) {
                unique.putIfAbsent(name.trim().toLowerCase(), name.trim());
            }
        }
        if (unique.isEmpty()) {
            throw new BadRequestException("Choose at least one recipient");
        }

        // Check EVERY receiver before creating anything: all or nothing
        List<User> online = new ArrayList<>();
        List<User> offline = new ArrayList<>();
        for (String name : unique.values()) {
            if (name.equalsIgnoreCase(senderUsername)) {
                throw new BadRequestException("You cannot send a file to yourself");
            }
            User receiver = getUser(name);
            requireContacts(sender, receiver);
            if (presenceService.isOnline(receiver.getUsername())) {
                online.add(receiver);
            } else {
                offline.add(receiver);
            }
        }

        if (!offline.isEmpty() && !storage.isConfigured()) {
            throw new ConflictException(String.join(", ", offline.stream().map(User::getUsername).toList())
                    + " offline and cloud storage is not set up, so the file can't be delivered later");
        }

        // ONE file record for everyone. It gets a storage key only if someone is offline.
        String key = offline.isEmpty() ? null : "transfers/" + UUID.randomUUID();
        LocalDateTime expiresAt = offline.isEmpty() ? null : LocalDateTime.now().plusHours(retentionHours);
        FileMetadata file = fileRepository.save(newFile(sender, req, key, expiresAt));

        List<TransferDto> transfers = new ArrayList<>();

        // Online receivers: a direct WebRTC transfer each (Task 1)
        for (User receiver : online) {
            FileTransfer t = transferRepository.save(newTransfer(file, sender, receiver,
                    DeliveryMethod.WEBRTC, TransferStatus.INITIATED, req.fileSize()));
            TransferDto dto = toDto(t, null);
            presenceService.sendTo(receiver.getUsername(), Map.of("type", "FILE_OFFER", "transfer", dto));
            transfers.add(dto);
        }

        // Offline receivers: an S3 transfer each, but only ONE upload (Task 2 + Task 4)
        for (User receiver : offline) {
            FileTransfer t = transferRepository.save(newTransfer(file, sender, receiver,
                    DeliveryMethod.S3, TransferStatus.UPLOADING, req.fileSize()));
            transfers.add(toDto(t, null));
        }

        String uploadUrl = key == null ? null : storage.presignUpload(key, file.getContentType());
        return new BatchTransferResponse(file.getId(), uploadUrl, transfers);
    }

    // ==================================================================
    // 2. S3: sender's browser finished uploading -> server CHECKS storage -> PENDING
    //    Works per FILE, so one upload serves every offline receiver (Task 4)
    // ==================================================================
    @Transactional
    public List<TransferDto> confirmFileUpload(Long fileId, String username) {
        FileMetadata file = fileRepository.findById(fileId)
                .orElseThrow(() -> new NotFoundException("File not found"));
        if (!file.getSender().getUsername().equals(username) || file.getS3ObjectKey() == null) {
            throw new NotFoundException("File not found");
        }

        List<FileTransfer> uploading = transferRepository
                .findByFileAndMethodAndStatus(file, DeliveryMethod.S3, TransferStatus.UPLOADING);
        if (uploading.isEmpty()) {
            // Already confirmed (duplicate request) -> return the same result
            List<FileTransfer> pending = transferRepository
                    .findByFileAndMethodAndStatus(file, DeliveryMethod.S3, TransferStatus.PENDING);
            if (!pending.isEmpty()) {
                return pending.stream().map(t -> toDto(t, null)).toList();
            }
            throw new ConflictException("This file is not uploading any more");
        }

        // Don't just trust the browser: ask storage if the object is really there, with the right size
        Optional<Long> storedSize = storage.objectSize(file.getS3ObjectKey());
        String problem = storedSize.isEmpty()
                ? "Upload not found in cloud storage"
                : !storedSize.get().equals(file.getFileSize())
                        ? "Uploaded size doesn't match (" + storedSize.get() + " of " + file.getFileSize() + " bytes)"
                        : null;

        List<TransferDto> result = new ArrayList<>();
        for (FileTransfer t : uploading) {
            if (problem == null) {
                t.setStatus(TransferStatus.PENDING);
                t.setTransferredBytes(t.getTotalBytes());
            } else {
                t.setStatus(TransferStatus.FAILED);
                t.setFailureReason(problem);
            }
            // If a receiver came online in the meantime, they see the file immediately
            result.add(notifyBoth(t));
        }
        if (problem != null) {
            releaseStorageAfterCommit(file);
        }
        return result;
    }

    /** Old single-transfer version: confirms the whole file, returns this transfer's result. */
    @Transactional
    public TransferDto confirmUpload(Long transferId, String username) {
        FileTransfer t = getTransferFor(transferId, username);
        if (t.getMethod() != DeliveryMethod.S3 || !t.getSender().getUsername().equals(username)) {
            throw new ForbiddenException("Only the sender of a cloud transfer can confirm the upload");
        }
        return confirmFileUpload(t.getFile().getId(), username).stream()
                .filter(d -> d.id().equals(transferId))
                .findFirst()
                .orElse(toDto(t, null));
    }

    // ==================================================================
    // 3. S3: files waiting for me (called when the receiver logs in)
    // ==================================================================
    @Transactional(readOnly = true)
    public List<TransferDto> pendingFor(String username) {
        User me = getUser(username);
        return transferRepository
                .findByReceiverAndMethodAndStatusOrderByStartedAtAsc(me, DeliveryMethod.S3, TransferStatus.PENDING)
                .stream().map(t -> toDto(t, null)).toList();
    }

    // ==================================================================
    // 4. S3: receiver asks for a short-lived download link
    // ==================================================================
    @Transactional(readOnly = true)
    public DownloadUrlResponse downloadUrl(Long transferId, String username) {
        FileTransfer t = getTransferFor(transferId, username);
        if (t.getMethod() != DeliveryMethod.S3 || !t.getReceiver().getUsername().equals(username)) {
            // Only the intended receiver may download. Everyone else: "doesn't exist".
            throw new NotFoundException("Transfer not found");
        }
        if (t.getStatus() != TransferStatus.PENDING) {
            throw new ConflictException("This file is not available for download (" + t.getStatus() + ")");
        }
        FileMetadata f = t.getFile();
        String url = storage.presignDownload(f.getS3ObjectKey(), f.getOriginalFilename());
        return new DownloadUrlResponse(url, storage.presignSeconds());
    }

    // ==================================================================
    // 5. WebRTC signalling: may "from" forward a message to "to" for this transfer?
    // ==================================================================
    @Transactional(readOnly = true)
    public boolean canRelaySignal(Long transferId, String from, String to) {
        return transferRepository.findById(transferId)
                .filter(t -> t.getMethod() == DeliveryMethod.WEBRTC && !t.getStatus().isFinal())
                .map(t -> {
                    String s = t.getSender().getUsername();
                    String r = t.getReceiver().getUsername();
                    return (s.equals(from) && r.equals(to)) || (s.equals(to) && r.equals(from));
                })
                .orElse(false);
    }

    // ==================================================================
    // 6. WebRTC: receiver reports progress (DataChannel open = IN_PROGRESS)
    // ==================================================================
    @Transactional
    public void updateProgress(Long transferId, String username, long bytes) {
        transferRepository.findById(transferId).ifPresent(t -> {
            if (t.getMethod() != DeliveryMethod.WEBRTC
                    || !t.getReceiver().getUsername().equals(username)
                    || t.getStatus().isFinal()) {
                return;
            }
            t.setStatus(TransferStatus.IN_PROGRESS);
            t.setTransferredBytes(Math.max(0, Math.min(bytes, t.getTotalBytes())));
        });
    }

    // ==================================================================
    // 7. Receiver acknowledges -> server compares checksums -> DELIVERED or FAILED
    //    (same for WebRTC and S3)
    // ==================================================================
    @Transactional
    public TransferDto acknowledge(Long transferId, String username, String receivedChecksum) {
        FileTransfer t = getTransferFor(transferId, username);
        if (!t.getReceiver().getUsername().equals(username)) {
            throw new ForbiddenException("Only the receiver can acknowledge a transfer");
        }

        // Duplicate ack (e.g. network retry) -> do nothing, return the same result
        if (t.getStatus() == TransferStatus.DELIVERED) {
            return toDto(t, null);
        }
        if (t.getStatus().isFinal()) {
            throw new ConflictException("This transfer has already " + t.getStatus().name().toLowerCase());
        }
        // Task 3: it was retried as a new transfer -> only the new one may be delivered (no duplicates)
        if (t.getRetriedAsId() != null) {
            throw new ConflictException("This transfer was replaced by a retry");
        }
        if (t.getMethod() == DeliveryMethod.S3 && t.getStatus() != TransferStatus.PENDING) {
            throw new ConflictException("This file hasn't finished uploading yet");
        }

        // NOTE: we RETURN a FAILED result instead of throwing an exception.
        // Throwing inside @Transactional would roll back - and the FAILED status would never be saved.
        if (!t.getFile().getChecksum().equalsIgnoreCase(receivedChecksum)) {
            t.setStatus(TransferStatus.FAILED);
            t.setFailureReason("Checksum mismatch: the received file is corrupted or incomplete");
        } else {
            t.setStatus(TransferStatus.DELIVERED);
            t.setTransferredBytes(t.getTotalBytes());
            t.setCompletedAt(LocalDateTime.now());
            t.setFailureReason(null);
        }
        // S3: the receiver has it (or it's broken) -> remove the stored copy if nobody else needs it
        releaseStorageAfterCommit(t.getFile());
        return notifyBoth(t);
    }

    // ==================================================================
    // 8. Either side reports a failure (connection failed, upload failed, ...)
    // ==================================================================
    @Transactional
    public TransferDto fail(Long transferId, String username, String reason) {
        FileTransfer t = getTransferFor(transferId, username);
        if (t.getStatus().isFinal() || t.getStatus() == TransferStatus.INTERRUPTED) {
            return toDto(t, null);   // already decided - don't overwrite it
        }

        String other = t.getSender().getUsername().equals(username)
                ? t.getReceiver().getUsername()
                : t.getSender().getUsername();

        // WebRTC: if the OTHER person is gone, the real cause is a disconnection -> INTERRUPTED (Task 3).
        // (For S3 the receiver is offline on purpose, so that rule doesn't apply.)
        if (t.getMethod() == DeliveryMethod.WEBRTC && !presenceService.isOnline(other)) {
            t.setStatus(TransferStatus.INTERRUPTED);
            t.setFailureReason(other + " disconnected during the transfer");
        } else {
            t.setStatus(TransferStatus.FAILED);
            t.setFailureReason(reason == null || reason.isBlank() ? "Transfer failed" : truncate(reason));
        }
        releaseStorageAfterCommit(t.getFile());
        return notifyBoth(t);
    }

    // ==================================================================
    // 9. A user went offline -> their unfinished transfers are INTERRUPTED (Task 3)
    // ==================================================================
    @Transactional
    public void interruptActiveTransfers(String username) {
        userRepository.findByUsername(username).ifPresent(user -> {
            for (FileTransfer t : transferRepository.findForUserWithStatus(user, ACTIVE)) {
                // S3 uploads only depend on the SENDER being online
                boolean affected = t.getMethod() == DeliveryMethod.WEBRTC
                        || t.getSender().getUsername().equals(username);
                if (!affected) continue;

                t.setStatus(TransferStatus.INTERRUPTED);
                t.setFailureReason(username + " disconnected during the transfer");
                releaseStorageAfterCommit(t.getFile());
                notifyBoth(t);
            }
        });
    }

    // ==================================================================
    // 10. Cleanup job: expire old stored files, fail uploads/transfers that never finished
    // ==================================================================
    @Transactional
    public int expireOldTransfers() {
        LocalDateTime now = LocalDateTime.now();
        int changed = 0;

        for (FileTransfer t : transferRepository.findExpired(DeliveryMethod.S3, TransferStatus.PENDING, now)) {
            t.setStatus(TransferStatus.EXPIRED);
            t.setFailureReason("Not downloaded within " + retentionHours + " hours");
            releaseStorageAfterCommit(t.getFile());
            notifyBoth(t);
            changed++;
        }

        LocalDateTime anHourAgo = now.minusHours(1);
        for (FileTransfer t : transferRepository.findStale(DeliveryMethod.S3, List.of(TransferStatus.UPLOADING), anHourAgo)) {
            t.setStatus(TransferStatus.FAILED);
            t.setFailureReason("Upload never completed");
            releaseStorageAfterCommit(t.getFile());
            notifyBoth(t);
            changed++;
        }
        for (FileTransfer t : transferRepository.findStale(DeliveryMethod.WEBRTC,
                List.of(TransferStatus.INITIATED, TransferStatus.IN_PROGRESS), anHourAgo)) {
            t.setStatus(TransferStatus.FAILED);
            t.setFailureReason("Transfer timed out");
            notifyBoth(t);
            changed++;
        }
        return changed;
    }

    // ==================================================================
    // 10b. Task 3: retry an interrupted or failed transfer
    //      The sender proves it's the SAME file (same SHA-256). The server then picks the
    //      method again: receiver online -> WebRTC, receiver offline -> S3 (the fallback).
    // ==================================================================
    @Transactional
    public BatchTransferResponse retry(Long transferId, String username, String checksum) {
        FileTransfer old = getTransferFor(transferId, username);
        if (!old.getSender().getUsername().equals(username)) {
            throw new ForbiddenException("Only the sender can retry a transfer");
        }
        if (old.getStatus() != TransferStatus.INTERRUPTED && old.getStatus() != TransferStatus.FAILED) {
            throw new ConflictException("Only interrupted or failed transfers can be retried");
        }
        if (old.getRetriedAsId() != null) {
            throw new ConflictException("This transfer was already retried");
        }
        FileMetadata f = old.getFile();
        if (!f.getChecksum().equalsIgnoreCase(checksum)) {
            throw new BadRequestException("That is not the same file (its SHA-256 is different)");
        }

        BatchTransferResponse result = initiateBatch(username, new BatchTransferRequest(
                List.of(old.getReceiver().getUsername()),
                f.getOriginalFilename(), f.getFileSize(), f.getContentType(), f.getChecksum()));

        old.setRetriedAsId(result.transfers().get(0).id());
        notifyBoth(old);   // both screens show the old card as "retried"
        return result;
    }

    // ==================================================================
    // 11. File history with one contact (oldest first)
    // ==================================================================
    @Transactional(readOnly = true)
    public List<TransferDto> history(String myUsername, String otherUsername, int limit) {
        User me = getUser(myUsername);
        User other = getUser(otherUsername);
        requireContacts(me, other);

        int size = Math.max(1, Math.min(limit, 200));
        List<TransferDto> list = new ArrayList<>(transferRepository
                .findConversation(me, other, PageRequest.of(0, size))
                .stream().map(t -> toDto(t, null)).toList());
        Collections.reverse(list);
        return list;
    }

    // ---------------- helpers ----------------

    /**
     * Delete the stored copy AFTER the database change is committed.
     * If we deleted first and the transaction then rolled back, the database would still say
     * "PENDING" for a file that no longer exists.
     */
    private void releaseStorageAfterCommit(FileMetadata file) {
        if (file.getS3ObjectKey() == null) return;   // WebRTC: nothing stored
        Long fileId = file.getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    storageCleanup.releaseIfUnused(fileId);
                }
            });
        } else {
            storageCleanup.releaseIfUnused(fileId);
        }
    }

    /** Send the latest state of a transfer to BOTH people so their screens stay in sync. */
    private TransferDto notifyBoth(FileTransfer t) {
        TransferDto dto = toDto(t, null);
        Map<String, Object> event = Map.of("type", "TRANSFER_UPDATE", "transfer", dto);
        presenceService.sendTo(t.getSender().getUsername(), event);
        presenceService.sendTo(t.getReceiver().getUsername(), event);
        return dto;
    }

    /** Load a transfer, but only if this user is the sender or the receiver (404 otherwise). */
    private FileTransfer getTransferFor(Long transferId, String username) {
        FileTransfer t = transferRepository.findById(transferId)
                .orElseThrow(() -> new NotFoundException("Transfer not found"));
        boolean involved = t.getSender().getUsername().equals(username)
                || t.getReceiver().getUsername().equals(username);
        if (!involved) {
            throw new NotFoundException("Transfer not found");
        }
        return t;
    }

    private FileMetadata newFile(User sender, BatchTransferRequest req, String s3Key, LocalDateTime expiresAt) {
        return FileMetadata.builder()
                .sender(sender)
                .originalFilename(req.fileName())
                .fileSize(req.fileSize())
                .contentType(req.contentType() == null || req.contentType().isBlank()
                        ? "application/octet-stream" : req.contentType())
                .checksum(req.checksum().toLowerCase())
                .s3ObjectKey(s3Key)        // NULL when everyone is online
                .expiresAt(expiresAt)      // NULL when everyone is online
                .build();
    }

    private FileTransfer newTransfer(FileMetadata file, User sender, User receiver,
                                     DeliveryMethod method, TransferStatus status, long size) {
        return FileTransfer.builder()
                .file(file)
                .sender(sender)
                .receiver(receiver)
                .method(method)
                .status(status)
                .transferredBytes(0L)
                .totalBytes(size)
                .build();
    }

    private void requireContacts(User a, User b) {
        boolean ok = contactRepository.findBetween(a, b)
                .map(c -> c.getStatus() == ContactStatus.ACCEPTED)
                .orElse(false);
        if (!ok) {
            throw new ForbiddenException(b.getUsername() + " is not your contact. You can only send files to contacts");
        }
    }

    private User getUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("User not found: " + username));
    }

    private String truncate(String s) {
        return s.length() > 255 ? s.substring(0, 255) : s;
    }

    private TransferDto toDto(FileTransfer t, String uploadUrl) {
        FileMetadata f = t.getFile();
        return new TransferDto(
                t.getId(),
                t.getSender().getUsername(),
                t.getReceiver().getUsername(),
                f.getOriginalFilename(),
                f.getFileSize(),
                f.getContentType(),
                f.getChecksum(),
                t.getMethod(),
                t.getStatus(),
                t.getTransferredBytes(),
                t.getFailureReason(),
                t.getStartedAt(),
                t.getCompletedAt(),
                t.getRetriedAsId(),
                uploadUrl);
    }

    private TransferDto withUploadUrl(TransferDto t, String uploadUrl) {
        return new TransferDto(t.id(), t.from(), t.to(), t.fileName(), t.fileSize(), t.contentType(),
                t.checksum(), t.method(), t.status(), t.transferredBytes(), t.failureReason(),
                t.createdAt(), t.completedAt(), t.retriedAsId(), uploadUrl);
    }
}
