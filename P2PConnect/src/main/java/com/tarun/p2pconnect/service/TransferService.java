package com.tarun.p2pconnect.service;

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
import com.tarun.p2pconnect.websocket.PresenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Manages direct (WebRTC) file transfers.
 *
 * IMPORTANT: this class only handles INFORMATION about transfers (name, size, checksum, status).
 * The file bytes travel browser -> browser and never reach this server.
 */
@Service
@RequiredArgsConstructor
public class TransferService {

    private static final List<TransferStatus> ACTIVE = List.of(TransferStatus.INITIATED, TransferStatus.IN_PROGRESS);

    private final FileMetadataRepository fileRepository;
    private final FileTransferRepository transferRepository;
    private final UserRepository userRepository;
    private final ContactRepository contactRepository;
    private final PresenceService presenceService;

    // ------------------------------------------------------------------
    // 1. Sender announces a file -> receiver gets a FILE_OFFER
    // ------------------------------------------------------------------
    @Transactional
    public TransferDto initiate(String senderUsername, InitiateTransferRequest req) {
        if (senderUsername.equalsIgnoreCase(req.receiver())) {
            throw new BadRequestException("You cannot send a file to yourself");
        }
        User sender = getUser(senderUsername);
        User receiver = getUser(req.receiver());
        requireContacts(sender, receiver);

        // Task 1 = both online. Offline receivers get S3 delivery in Phase 4.
        if (!presenceService.isOnline(receiver.getUsername())) {
            throw new ConflictException(receiver.getUsername() + " is offline. Offline delivery (S3) is coming in Phase 4");
        }

        FileMetadata file = fileRepository.save(FileMetadata.builder()
                .sender(sender)
                .originalFilename(req.fileName())
                .fileSize(req.fileSize())
                .contentType(req.contentType() == null || req.contentType().isBlank()
                        ? "application/octet-stream" : req.contentType())
                .checksum(req.checksum().toLowerCase())
                .s3ObjectKey(null)                       // direct transfer: nothing stored
                .build());

        FileTransfer transfer = transferRepository.save(FileTransfer.builder()
                .file(file)
                .sender(sender)
                .receiver(receiver)
                .method(DeliveryMethod.WEBRTC)
                .status(TransferStatus.INITIATED)
                .transferredBytes(0L)
                .totalBytes(req.fileSize())
                .build());

        TransferDto dto = toDto(transfer);
        presenceService.sendTo(receiver.getUsername(), Map.of("type", "FILE_OFFER", "transfer", dto));
        return dto;
    }

    // ------------------------------------------------------------------
    // 2. Signalling: may "from" forward a WebRTC message to "to" for this transfer?
    // ------------------------------------------------------------------
    @Transactional(readOnly = true)
    public boolean canRelaySignal(Long transferId, String from, String to) {
        return transferRepository.findById(transferId)
                .filter(t -> !t.getStatus().isFinal())
                .map(t -> {
                    String s = t.getSender().getUsername();
                    String r = t.getReceiver().getUsername();
                    return (s.equals(from) && r.equals(to)) || (s.equals(to) && r.equals(from));
                })
                .orElse(false);
    }

    // ------------------------------------------------------------------
    // 3. Receiver reports progress (DataChannel open = IN_PROGRESS)
    // ------------------------------------------------------------------
    @Transactional
    public void updateProgress(Long transferId, String username, long bytes) {
        transferRepository.findById(transferId).ifPresent(t -> {
            if (!t.getReceiver().getUsername().equals(username) || t.getStatus().isFinal()) {
                return;   // only the receiver may report, and only for unfinished transfers
            }
            t.setStatus(TransferStatus.IN_PROGRESS);
            t.setTransferredBytes(Math.max(0, Math.min(bytes, t.getTotalBytes())));
        });
    }

    // ------------------------------------------------------------------
    // 4. Receiver acknowledges -> server compares checksums -> DELIVERED or FAILED
    // ------------------------------------------------------------------
    @Transactional
    public TransferDto acknowledge(Long transferId, String username, String receivedChecksum) {
        FileTransfer t = getTransferFor(transferId, username);
        if (!t.getReceiver().getUsername().equals(username)) {
            throw new ForbiddenException("Only the receiver can acknowledge a transfer");
        }

        // Duplicate ack (e.g. network retry) -> do nothing, return the same result
        if (t.getStatus() == TransferStatus.DELIVERED) {
            return toDto(t);
        }
        if (t.getStatus() == TransferStatus.FAILED) {
            throw new ConflictException("This transfer has already failed");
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
        return notifyBoth(t);
    }

    // ------------------------------------------------------------------
    // 5. Either side reports a failure (connection failed, user cancelled, ...)
    // ------------------------------------------------------------------
    @Transactional
    public TransferDto fail(Long transferId, String username, String reason) {
        FileTransfer t = getTransferFor(transferId, username);
        if (t.getStatus().isFinal() || t.getStatus() == TransferStatus.INTERRUPTED) {
            return toDto(t);   // already decided - don't overwrite it
        }

        // If the OTHER person is gone, the real cause is a disconnection -> INTERRUPTED (Task 3).
        // Otherwise it's a genuine failure (connection couldn't be set up, etc.).
        String other = t.getSender().getUsername().equals(username)
                ? t.getReceiver().getUsername()
                : t.getSender().getUsername();
        if (!presenceService.isOnline(other)) {
            t.setStatus(TransferStatus.INTERRUPTED);
            t.setFailureReason(other + " disconnected during the transfer");
        } else {
            t.setStatus(TransferStatus.FAILED);
            t.setFailureReason(reason == null || reason.isBlank() ? "Transfer failed" : truncate(reason));
        }
        return notifyBoth(t);
    }

    // ------------------------------------------------------------------
    // 6. A user went offline -> every unfinished transfer of theirs is INTERRUPTED (Task 3)
    // ------------------------------------------------------------------
    @Transactional
    public void interruptActiveTransfers(String username) {
        userRepository.findByUsername(username).ifPresent(user -> {
            for (FileTransfer t : transferRepository.findForUserWithStatus(user, ACTIVE)) {
                t.setStatus(TransferStatus.INTERRUPTED);
                t.setFailureReason(username + " disconnected during the transfer");
                notifyBoth(t);
            }
        });
    }

    // ------------------------------------------------------------------
    // 7. File history with one contact (oldest first)
    // ------------------------------------------------------------------
    @Transactional(readOnly = true)
    public List<TransferDto> history(String myUsername, String otherUsername, int limit) {
        User me = getUser(myUsername);
        User other = getUser(otherUsername);
        requireContacts(me, other);

        int size = Math.max(1, Math.min(limit, 200));
        List<TransferDto> list = new ArrayList<>(transferRepository
                .findConversation(me, other, PageRequest.of(0, size))
                .stream().map(this::toDto).toList());
        Collections.reverse(list);
        return list;
    }

    // ---------------- helpers ----------------

    /** Send the latest state of a transfer to BOTH people so their screens stay in sync. */
    private TransferDto notifyBoth(FileTransfer t) {
        TransferDto dto = toDto(t);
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

    private void requireContacts(User a, User b) {
        boolean ok = contactRepository.findBetween(a, b)
                .map(c -> c.getStatus() == ContactStatus.ACCEPTED)
                .orElse(false);
        if (!ok) {
            throw new ForbiddenException("You can only send files to your contacts");
        }
    }

    private User getUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("User not found: " + username));
    }

    private String truncate(String s) {
        return s.length() > 255 ? s.substring(0, 255) : s;
    }

    private TransferDto toDto(FileTransfer t) {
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
                t.getCompletedAt());
    }
}
