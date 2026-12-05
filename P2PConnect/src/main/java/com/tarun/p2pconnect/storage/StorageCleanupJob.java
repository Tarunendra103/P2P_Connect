package com.tarun.p2pconnect.storage;

import com.tarun.p2pconnect.service.TransferService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs in the background every few minutes (Spring Scheduler):
 *   1. expire files nobody downloaded in time, and fail uploads that never finished
 *   2. delete every stored file that nobody needs any more
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StorageCleanupJob {

    private final TransferService transferService;
    private final StorageCleanupService storageCleanupService;

    @Scheduled(initialDelay = 60_000, fixedDelayString = "${files.cleanup-interval-ms:600000}")
    public void run() {
        int expired = transferService.expireOldTransfers();
        int deleted = storageCleanupService.sweep();
        if (expired > 0 || deleted > 0) {
            log.info("Cleanup: {} transfer(s) expired/failed, {} file(s) deleted from storage", expired, deleted);
        }
    }
}
