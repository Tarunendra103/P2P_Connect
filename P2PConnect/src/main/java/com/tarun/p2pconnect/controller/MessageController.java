package com.tarun.p2pconnect.controller;

import com.tarun.p2pconnect.dto.MessageDto;
import com.tarun.p2pconnect.service.MessageService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Sending happens over the WebSocket (real time).
 * This REST endpoint is only for loading OLD messages when you open a chat.
 */
@RestController
@RequestMapping("/api/messages")
@RequiredArgsConstructor
public class MessageController {

    private final MessageService messageService;

    @GetMapping("/{username}")
    public List<MessageDto> conversation(Authentication auth,
                                         @PathVariable String username,
                                         @RequestParam(defaultValue = "50") int limit) {
        return messageService.getConversation(auth.getName(), username, limit);
    }
}
