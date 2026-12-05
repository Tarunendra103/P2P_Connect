package com.tarun.p2pconnect.websocket;

import com.tarun.p2pconnect.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

/**
 * Runs ONCE, when a client first opens the WebSocket ("the handshake").
 *
 * Browsers cannot add an "Authorization" header to a WebSocket request,
 * so the client sends the JWT in the URL instead:   ws://localhost:8080/ws?token=eyJhb...
 *
 * Valid token   -> remember the username on the connection, allow it.
 * Invalid/none  -> refuse with 401, the connection never opens.
 */
@Component
@RequiredArgsConstructor
public class JwtHandshakeInterceptor implements HandshakeInterceptor {

    public static final String USERNAME_ATTR = "username";

    private final JwtService jwtService;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String token = UriComponentsBuilder.fromUri(request.getURI())
                .build()
                .getQueryParams()
                .getFirst("token");

        if (token == null || !jwtService.isTokenValid(token)) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;   // handshake refused
        }

        // Stored on the connection; the handler reads it for every message
        attributes.put(USERNAME_ATTR, jwtService.extractUsername(token));
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // nothing to do
    }
}
