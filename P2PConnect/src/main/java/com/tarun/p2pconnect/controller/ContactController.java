package com.tarun.p2pconnect.controller;

import com.tarun.p2pconnect.dto.ContactRequestDto;
import com.tarun.p2pconnect.dto.ContactResponse;
import com.tarun.p2pconnect.service.ContactService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/contacts")
@RequiredArgsConstructor
public class ContactController {

    private final ContactService contactService;

    // "Who am I" always comes from the TOKEN (auth.getName()), never from the request body
    @PostMapping("/request")
    public ResponseEntity<ContactResponse> sendRequest(Authentication auth,
                                                       @Valid @RequestBody ContactRequestDto body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(contactService.sendRequest(auth.getName(), body.username()));
    }

    @GetMapping("/requests")
    public List<ContactResponse> incoming(Authentication auth) {
        return contactService.getIncomingRequests(auth.getName());
    }

    @PostMapping("/{id}/accept")
    public ContactResponse accept(Authentication auth, @PathVariable Long id) {
        return contactService.respond(auth.getName(), id, true);
    }

    @PostMapping("/{id}/reject")
    public ContactResponse reject(Authentication auth, @PathVariable Long id) {
        return contactService.respond(auth.getName(), id, false);
    }

    @GetMapping
    public List<ContactResponse> myContacts(Authentication auth) {
        return contactService.getContacts(auth.getName());
    }
}
