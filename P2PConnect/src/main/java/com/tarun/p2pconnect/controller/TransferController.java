package com.tarun.p2pconnect.controller;

import com.tarun.p2pconnect.dto.AckRequest;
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
 * Only metadata (name, size, checksum) and status changes go through the server.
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

    @GetMapping("/with/{username}")
    public List<TransferDto> history(Authentication auth, @PathVariable String username,
                                     @RequestParam(defaultValue = "50") int limit) {
        return transferService.history(auth.getName(), username, limit);
    }
}
