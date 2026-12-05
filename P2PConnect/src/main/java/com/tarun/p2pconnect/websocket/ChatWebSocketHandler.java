package com.tarun.p2pconnect.websocket;

import com.tarun.p2pconnect.dto.MessageDto;
import com.tarun.p2pconnect.dto.WsIncoming;
import com.tarun.p2pconnect.service.ContactService;
import com.tarun.p2pconnect.service.MessageService;
import com.tarun.p2pconnect.service.TransferService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.Set;

/**
 * Handles the life of every WebSocket connection:
 *   1. connected      -> mark online, tell contacts, deliver messages that arrived while offline
 *   2. message comes  -> look at its "type" and act (CHAT, SIGNAL for WebRTC, TRANSFER_PROGRESS)
 *   3. disconnected   -> mark offline, tell contacts
 *
 * Every JSON message has a "type" field, so one connection can carry many kinds of events.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatWebSocketHandler extends TextWebSocketHandler {

    private final PresenceService presenceService;
    private final ContactService contactService;
    private final MessageService messageService;
    private final TransferService transferService;
    private final ObjectMapper objectMapper;

    private static final Set<String> SIGNAL_TYPES = Set.of("offer", "answer", "ice");

    // ---------------- 1. CONNECTED ----------------
    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String username = usernameOf(session);
        presenceService.register(username, session);
        log.info("{} is ONLINE", username);

        presenceService.sendTo(username, Map.of("type", "CONNECTED", "username", username));
        broadcastPresence(username, true);
        deliverPendingMessages(username);
    }

    // ---------------- 2. MESSAGE RECEIVED ----------------
    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage textMessage) {
        String username = usernameOf(session);
        try {
            WsIncoming in = objectMapper.readValue(textMessage.getPayload(), WsIncoming.class);
            if (in.type() == null) {
                sendError(username, "Missing 'type'");
                return;
            }
            switch (in.type()) {
                case "CHAT" -> handleChat(username, in);
                case "SIGNAL" -> handleSignal(username, in);
                case "TRANSFER_PROGRESS" -> handleProgress(username, in);
                case "PING" -> presenceService.sendTo(username, Map.of("type", "PONG"));
                default     -> sendError(username, "Unknown type: " + in.type());
            }
        } catch (Exception e) {
            // Business errors (not contacts, empty message...) go back to the sender, not into the logs as crashes
            sendError(username, e.getMessage() != null ? e.getMessage() : "Invalid message");
        }
    }

    private void handleChat(String from, WsIncoming in) {
        if (in.to() == null || in.to().isBlank()) {
            sendError(from, "Missing 'to'");
            return;
        }

        // 1) Save first (status SENT). Even if delivery fails, the message is not lost.
        MessageDto message = messageService.save(from, in.to(), in.content());

        // 2) Receiver online? Push it to them right now and mark DELIVERED.
        boolean pushed = presenceService.sendTo(in.to(), Map.of("type", "MESSAGE", "message", message));
        if (pushed) {
            message = messageService.markDelivered(message.id());
        }

        // 3) Confirm to the sender with the final status (SENT = stored, DELIVERED = they got it)
        presenceService.sendTo(from, Map.of("type", "MESSAGE_SENT", "message", message));
    }

    /**
     * WebRTC signalling: forward offer / answer / ICE candidates between the two browsers.
     * The server does NOT read or change "data" - it is just the messenger that lets the
     * two browsers find each other. After that, the file goes directly between them.
     */
    private void handleSignal(String from, WsIncoming in) {
        if (in.to() == null || in.transferId() == null || in.data() == null
                || in.signalType() == null || !SIGNAL_TYPES.contains(in.signalType())) {
            sendError(from, "Invalid signal");
            return;
        }
        // Security: only the two people in THIS transfer may signal each other
        if (!transferService.canRelaySignal(in.transferId(), from, in.to())) {
            sendError(from, "Not allowed to signal for this transfer");
            return;
        }
        boolean delivered = presenceService.sendTo(in.to(), Map.of(
                "type", "SIGNAL",
                "from", from,
                "transferId", in.transferId(),
                "signalType", in.signalType(),
                "data", in.data()));
        if (!delivered) {
            sendError(from, in.to() + " is no longer online");
        }
    }

    /** Receiver tells us how many bytes have arrived (stored as transferred_bytes). */
    private void handleProgress(String username, WsIncoming in) {
        if (in.transferId() == null) {
            sendError(username, "Missing transferId");
            return;
        }
        transferService.updateProgress(in.transferId(), username, in.bytes() == null ? 0 : in.bytes());
    }

    // ---------------- 3. DISCONNECTED ----------------
    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String username = usernameOf(session);
        if (presenceService.unregister(username, session.getId())) {
            log.info("{} is OFFLINE", username);
            broadcastPresence(username, false);
            // Task 3: any transfer this user was part of can't finish now -> INTERRUPTED (never DELIVERED)
            transferService.interruptActiveTransfers(username);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("Transport error for {}: {}", usernameOf(session), exception.getMessage());
    }

    // ---------------- helpers ----------------

    /** Tell all my contacts that I just came online / went offline. */
    private void broadcastPresence(String username, boolean online) {
        for (String contact : contactService.getContactUsernames(username)) {
            presenceService.sendTo(contact, Map.of("type", "PRESENCE", "username", username, "online", online));
        }
    }

    /** Messages that were sent to me while I was offline: deliver them now. */
    private void deliverPendingMessages(String username) {
        for (MessageDto pending : messageService.getUndelivered(username)) {
            boolean pushed = presenceService.sendTo(username, Map.of("type", "MESSAGE", "message", pending));
            if (!pushed) {
                return; // connection dropped again, the rest stays SENT for next time
            }
            messageService.markDelivered(pending.id());
            // Tell the original sender (if online) that their message finally arrived: ✓ -> ✓✓
            presenceService.sendTo(pending.from(),
                    Map.of("type", "MESSAGE_STATUS", "messageId", pending.id(), "status", "DELIVERED"));
        }
    }

    private void sendError(String username, String message) {
        presenceService.sendTo(username, Map.of("type", "ERROR", "message", message));
    }

    private String usernameOf(WebSocketSession session) {
        return (String) session.getAttributes().get(JwtHandshakeInterceptor.USERNAME_ATTR);
    }
}
