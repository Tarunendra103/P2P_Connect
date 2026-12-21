package com.tarun.p2pconnect.controller;

import com.tarun.p2pconnect.dto.AckRequest;
import com.tarun.p2pconnect.dto.BatchTransferRequest;
import com.tarun.p2pconnect.dto.BatchTransferResponse;
import com.tarun.p2pconnect.dto.RetryRequest;
import com.tarun.p2pconnect.dto.DownloadUrlResponse;
import com.tarun.p2pconnect.dto.FailRequest;
import com.tarun.p2pconnect.dto.InitiateTransferRequest;
import com.tarun.p2pconnect.dto.TransferDto;
import com.tarun.p2pconnect.service.TransferService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST endpoints for file transfers. Notice: NONE of them accepts file bytes.
 * Only metadata (name, size, checksum), status changes and signed S3 links go through the server.
 */
@RestController
@RequestMapping("/api/transfers")
@RequiredArgsConstructor
public class TransferController {

    private final TransferService transferService;

    @PostMapping
    public ResponseEntity<TransferDto> initiate(Authentication auth,
                                                @Valid @RequestBody InitiateTransferRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(transferService.initiate(auth.getName(), body));
    }

    // Task 4: one file -> many recipients (online ones get WebRTC, offline ones share one S3 copy)
    @PostMapping("/batch")
    public ResponseEntity<BatchTransferResponse> initiateBatch(Authentication auth,
                                                               @Valid @RequestBody BatchTransferRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(transferService.initiateBatch(auth.getName(), body));
    }

    // Task 4: the ONE shared upload finished -> every offline recipient becomes PENDING
    @PostMapping("/files/{fileId}/uploaded")
    public List<TransferDto> fileUploaded(Authentication auth, @PathVariable Long fileId) {
        return transferService.confirmFileUpload(fileId, auth.getName());
    }

    // Task 3: retry an interrupted / failed transfer with the same file (same SHA-256)
    @PostMapping("/{id}/retry")
    public ResponseEntity<BatchTransferResponse> retry(Authentication auth, @PathVariable Long id,
                                                       @Valid @RequestBody RetryRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(transferService.retry(id, auth.getName(), body.checksum()));
    }

    @PostMapping("/{id}/ack")
    public TransferDto acknowledge(Authentication auth, @PathVariable Long id,
                                   @Valid @RequestBody AckRequest body) {
        return transferService.acknowledge(id, auth.getName(), body.checksum());
    }

    @PostMapping("/{id}/fail")
    public TransferDto fail(Authentication auth, @PathVariable Long id,
                            @Valid @RequestBody(required = false) FailRequest body) {
        return transferService.fail(id, auth.getName(), body == null ? null : body.reason());
    }

    // S3: sender's browser finished uploading -> server verifies the object -> PENDING
    @PostMapping("/{id}/uploaded")
    public TransferDto uploaded(Authentication auth, @PathVariable Long id) {
        return transferService.confirmUpload(id, auth.getName());
    }

    // S3: files waiting for me (offline delivery)
    @GetMapping("/pending")
    public List<TransferDto> pending(Authentication auth) {
        return transferService.pendingFor(auth.getName());
    }

    // S3: a short-lived signed link to download one file directly from storage
    @GetMapping("/{id}/download")
    public DownloadUrlResponse download(Authentication auth, @PathVariable Long id) {
        return transferService.downloadUrl(id, auth.getName());
    }

    @GetMapping("/with/{username}")
    public List<TransferDto> history(Authentication auth, @PathVariable String username,
                                     @RequestParam(defaultValue = "50") int limit) {
        return transferService.history(auth.getName(), username, limit);
    }
}
