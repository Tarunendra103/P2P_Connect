package com.tarun.p2pconnect.repository;

import com.tarun.p2pconnect.entity.FileTransfer;
import com.tarun.p2pconnect.entity.TransferStatus;
import com.tarun.p2pconnect.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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
}
