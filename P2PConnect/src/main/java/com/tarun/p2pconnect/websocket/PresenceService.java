package com.tarun.p2pconnect.websocket;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers WHO is online right now and HOW to reach them.
 *
 *   "tarun" -> tarun's open WebSocket connection
 *   "rahul" -> rahul's open WebSocket connection
 *
 * If a username is in this map, that user is ONLINE.
 * Kept in memory (not MySQL) because it changes constantly and is
 * only true while the server is running.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PresenceService {

    /** Custom close code (4000-4999 are free for apps): "you logged in somewhere else" */
    public static final CloseStatus REPLACED = new CloseStatus(4000, "Logged in from another tab");

    private static final int SEND_TIME_LIMIT_MS = 10_000;
    private static final int BUFFER_SIZE_LIMIT = 512 * 1024;

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;

    /** Mark user online. If they already had a connection (another tab), close the old one. */
    public void register(String username, WebSocketSession rawSession) {
        // The decorator makes sending thread-safe: two threads can't write to one socket at the same time
        WebSocketSession session =
                new ConcurrentWebSocketSessionDecorator(rawSession, SEND_TIME_LIMIT_MS, BUFFER_SIZE_LIMIT);

        WebSocketSession previous = sessions.put(username, session);
        if (previous != null && previous.isOpen()) {
            try {
                previous.close(REPLACED);
            } catch (Exception e) {
                log.warn("Could not close old session of {}", username);
            }
        }
    }

    /**
     * Mark user offline - but ONLY if the closing connection is the current one.
     * (When an old tab is replaced, its close event must not log out the new tab.)
     * @return true if the user is now offline
     */
    public boolean unregister(String username, String sessionId) {
        boolean[] removed = {false};
        sessions.computeIfPresent(username, (user, current) -> {
            if (current.getId().equals(sessionId)) {
                removed[0] = true;
                return null;          // returning null removes the entry
            }
            return current;
        });
        return removed[0];
    }

    public boolean isOnline(String username) {
        return sessions.containsKey(username);
    }

    /** Send any object as JSON to a user. Returns false if they are offline or the send failed. */
    public boolean sendTo(String username, Object payload) {
        WebSocketSession session = sessions.get(username);
        if (session == null || !session.isOpen()) {
            return false;
        }
        try {
            String json = objectMapper.writeValueAsString(payload);
            session.sendMessage(new TextMessage(json));
            return true;
        } catch (Exception e) {
            log.warn("Failed to send to {}: {}", username, e.getMessage());
            return false;
        }
    }
}
