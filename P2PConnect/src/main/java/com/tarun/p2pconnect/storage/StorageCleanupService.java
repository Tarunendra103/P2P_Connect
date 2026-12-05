package com.tarun.p2pconnect.storage;

import com.tarun.p2pconnect.entity.FileMetadata;
import com.tarun.p2pconnect.entity.TransferStatus;
import com.tarun.p2pconnect.repository.FileMetadataRepository;
import com.tarun.p2pconnect.repository.FileTransferRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Decides when a stored file can be removed from cloud storage.
 *
 * Rule: delete the object only when NOBODY is still waiting for it
 * (no transfer of this file is UPLOADING or PENDING). With several receivers
 * sharing one stored file (Task 4), it stays until the last one is done.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StorageCleanupService {

    private static final List<TransferStatus> STILL_NEEDED = List.of(TransferStatus.UPLOADING, TransferStatus.PENDING);

    private final FileMetadataRepository fileRepository;
    private final FileTransferRepository transferRepository;
    private final CloudStorageService storage;

    /**
     * Called right after a transfer is delivered / failed / expired.
     * REQUIRES_NEW = runs in its own fresh transaction, because it is called
     * AFTER the caller's transaction has already committed.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void releaseIfUnused(Long fileId) {
        fileRepository.findById(fileId).ifPresent(this::release);
    }

    /** Safety net for the scheduled job: catches anything a failed delete left behind. */
    @Transactional
    public int sweep() {
        int deleted = 0;
        for (FileMetadata file : fileRepository.findStillInStorage()) {
            if (release(file)) deleted++;
        }
        return deleted;
    }

    private boolean release(FileMetadata file) {
        if (file.getS3ObjectKey() == null || file.getStorageDeletedAt() != null) {
            return false;   // never stored, or already deleted
        }
        if (transferRepository.existsByFileAndStatusIn(file, STILL_NEEDED)) {
            return false;   // someone still needs it
        }
        if (storage.delete(file.getS3ObjectKey())) {
            file.setStorageDeletedAt(LocalDateTime.now());
            return true;
        }
        return false;       // delete failed -> the next sweep tries again
    }
}
