package com.tarun.p2pconnect.service;

import com.tarun.p2pconnect.dto.MessageDto;
import com.tarun.p2pconnect.entity.ContactStatus;
import com.tarun.p2pconnect.entity.Message;
import com.tarun.p2pconnect.entity.MessageStatus;
import com.tarun.p2pconnect.entity.User;
import com.tarun.p2pconnect.exception.BadRequestException;
import com.tarun.p2pconnect.exception.ForbiddenException;
import com.tarun.p2pconnect.exception.NotFoundException;
import com.tarun.p2pconnect.repository.ContactRepository;
import com.tarun.p2pconnect.repository.MessageRepository;
import com.tarun.p2pconnect.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
public class MessageService {

    private static final int MAX_LENGTH = 2000;
    private static final int MAX_HISTORY = 200;

    private final MessageRepository messageRepository;
    private final UserRepository userRepository;
    private final ContactRepository contactRepository;

    /** Save a new message. Status starts as SENT (stored, not yet delivered). */
    @Transactional
    public MessageDto save(String fromUsername, String toUsername, String content) {
        if (content == null || content.isBlank()) {
            throw new BadRequestException("Message cannot be empty");
        }
        if (content.length() > MAX_LENGTH) {
            throw new BadRequestException("Message too long (max " + MAX_LENGTH + " characters)");
        }

        User sender = getUser(fromUsername);
        User receiver = getUser(toUsername);
        requireContacts(sender, receiver);

        Message saved = messageRepository.save(Message.builder()
                .sender(sender)
                .receiver(receiver)
                .content(content.trim())
                .status(MessageStatus.SENT)
                .build());

        return toDto(saved);
    }

    /** Called after the message was pushed to the receiver's open connection. */
    @Transactional
    public MessageDto markDelivered(Long messageId) {
        Message m = messageRepository.findById(messageId)
                .orElseThrow(() -> new NotFoundException("Message not found"));
        if (m.getStatus() != MessageStatus.DELIVERED) {
            m.setStatus(MessageStatus.DELIVERED);
            m.setDeliveredAt(LocalDateTime.now());
        }
        return toDto(m);
    }

    /** Messages that arrived while this user was offline. */
    @Transactional(readOnly = true)
    public List<MessageDto> getUndelivered(String username) {
        User me = getUser(username);
        return messageRepository.findByReceiverAndStatusOrderByCreatedAtAsc(me, MessageStatus.SENT)
                .stream().map(this::toDto).toList();
    }

    /** Chat history with one contact, oldest first. */
    @Transactional(readOnly = true)
    public List<MessageDto> getConversation(String myUsername, String otherUsername, int limit) {
        User me = getUser(myUsername);
        User other = getUser(otherUsername);
        requireContacts(me, other);

        int size = Math.max(1, Math.min(limit, MAX_HISTORY));
        List<MessageDto> newestFirst = messageRepository
                .findConversation(me, other, PageRequest.of(0, size))
                .stream().map(this::toDto).toList();

        List<MessageDto> oldestFirst = new ArrayList<>(newestFirst);
        Collections.reverse(oldestFirst);
        return oldestFirst;
    }

    // ---------- helpers ----------

    /** Only ACCEPTED contacts may talk to each other. 403 otherwise. */
    private void requireContacts(User a, User b) {
        boolean ok = contactRepository.findBetween(a, b)
                .map(c -> c.getStatus() == ContactStatus.ACCEPTED)
                .orElse(false);
        if (!ok) {
            throw new ForbiddenException("You can only message your contacts");
        }
    }

    private User getUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("User not found: " + username));
    }

    private MessageDto toDto(Message m) {
        return new MessageDto(m.getId(), m.getSender().getUsername(), m.getReceiver().getUsername(),
                m.getContent(), m.getStatus(), m.getCreatedAt());
    }
}
