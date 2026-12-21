package com.tarun.p2pconnect.repository;

import com.tarun.p2pconnect.entity.DeliveryMethod;
import com.tarun.p2pconnect.entity.FileMetadata;
import com.tarun.p2pconnect.entity.FileTransfer;
import com.tarun.p2pconnect.entity.TransferStatus;
import com.tarun.p2pconnect.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface FileTransferRepository extends JpaRepository<FileTransfer, Long> {

    // Transfers where this user is sender OR receiver and the status is one of the given ones
    @Query("""
           SELECT t FROM FileTransfer t
           WHERE (t.sender = :user OR t.receiver = :user)
             AND t.status IN :statuses
           """)
    List<FileTransfer> findForUserWithStatus(@Param("user") User user,
                                             @Param("statuses") Collection<TransferStatus> statuses);

    // File history between two users, newest first
    @Query("""
           SELECT t FROM FileTransfer t
           WHERE (t.sender = :a AND t.receiver = :b)
              OR (t.sender = :b AND t.receiver = :a)
           ORDER BY t.startedAt DESC, t.id DESC
           """)
    List<FileTransfer> findConversation(@Param("a") User a, @Param("b") User b, Pageable pageable);

    // Files waiting for me (offline delivery)
    List<FileTransfer> findByReceiverAndMethodAndStatusOrderByStartedAtAsc(User receiver,
                                                                           DeliveryMethod method,
                                                                           TransferStatus status);

    // Task 4: all transfers of one shared file with a given method + status (e.g. every UPLOADING one)
    List<FileTransfer> findByFileAndMethodAndStatus(FileMetadata file, DeliveryMethod method, TransferStatus status);

    // Is anyone still waiting for this stored file? (decides if the S3 object can be deleted)
    boolean existsByFileAndStatusIn(FileMetadata file, Collection<TransferStatus> statuses);

    // Cleanup job: stored files whose retention period is over
    @Query("""
           SELECT t FROM FileTransfer t
           WHERE t.method = :method AND t.status = :status AND t.file.expiresAt < :now
           """)
    List<FileTransfer> findExpired(@Param("method") DeliveryMethod method,
                                   @Param("status") TransferStatus status,
                                   @Param("now") LocalDateTime now);

    // Cleanup job: uploads that started long ago and never finished
    @Query("""
           SELECT t FROM FileTransfer t
           WHERE t.method = :method AND t.status IN :statuses AND t.startedAt < :cutoff
           """)
    List<FileTransfer> findStale(@Param("method") DeliveryMethod method,
                                 @Param("statuses") Collection<TransferStatus> statuses,
                                 @Param("cutoff") LocalDateTime cutoff);
}
