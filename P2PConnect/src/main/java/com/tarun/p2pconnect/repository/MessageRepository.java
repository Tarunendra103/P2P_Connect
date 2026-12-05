package com.tarun.p2pconnect.repository;

import com.tarun.p2pconnect.entity.Message;
import com.tarun.p2pconnect.entity.MessageStatus;
import com.tarun.p2pconnect.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MessageRepository extends JpaRepository<Message, Long> {

    // Chat history between two users, NEWEST first (we reverse it in the service)
    @Query("""
           SELECT m FROM Message m
           WHERE (m.sender = :a AND m.receiver = :b)
              OR (m.sender = :b AND m.receiver = :a)
           ORDER BY m.createdAt DESC, m.id DESC
           """)
    List<Message> findConversation(@Param("a") User a, @Param("b") User b, Pageable pageable);

    // Messages that were sent while the receiver was offline
    List<Message> findByReceiverAndStatusOrderByCreatedAtAsc(User receiver, MessageStatus status);
}
