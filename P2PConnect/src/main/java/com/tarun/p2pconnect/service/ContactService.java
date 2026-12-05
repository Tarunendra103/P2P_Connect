package com.tarun.p2pconnect.service;

import com.tarun.p2pconnect.dto.ContactResponse;
import com.tarun.p2pconnect.entity.Contact;
import com.tarun.p2pconnect.entity.ContactStatus;
import com.tarun.p2pconnect.entity.User;
import com.tarun.p2pconnect.exception.BadRequestException;
import com.tarun.p2pconnect.exception.ConflictException;
import com.tarun.p2pconnect.exception.NotFoundException;
import com.tarun.p2pconnect.repository.ContactRepository;
import com.tarun.p2pconnect.repository.UserRepository;
import com.tarun.p2pconnect.websocket.PresenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ContactService {

    private final ContactRepository contactRepository;
    private final UserRepository userRepository;
    private final PresenceService presenceService;

    @Transactional
    public ContactResponse sendRequest(String myUsername, String targetUsername) {
        if (myUsername.equalsIgnoreCase(targetUsername)) {
            throw new BadRequestException("You cannot add yourself");
        }

        User me = getUser(myUsername);
        User target = userRepository.findByUsername(targetUsername)
                .orElseThrow(() -> new NotFoundException("User not found"));

        contactRepository.findBetween(me, target).ifPresent(existing -> {
            throw new ConflictException(switch (existing.getStatus()) {
                case ACCEPTED -> "You are already contacts";
                case PENDING  -> "A request between you already exists";
                case REJECTED -> "This request was rejected";
            });
        });

        Contact saved = contactRepository.save(Contact.builder()
                .requester(me)
                .receiver(target)
                .status(ContactStatus.PENDING)
                .build());

        // Live notification: if the target is online, their screen updates instantly
        presenceService.sendTo(target.getUsername(),
                Map.of("type", "CONTACT_REQUEST", "from", me.getUsername()));

        return toResponse(saved, me);
    }

    @Transactional(readOnly = true)
    public List<ContactResponse> getIncomingRequests(String myUsername) {
        User me = getUser(myUsername);
        return contactRepository.findByReceiverAndStatus(me, ContactStatus.PENDING)
                .stream()
                .map(c -> toResponse(c, me))
                .toList();
    }

    @Transactional
    public ContactResponse respond(String myUsername, Long contactId, boolean accept) {
        User me = getUser(myUsername);
        Contact contact = contactRepository.findById(contactId)
                .orElseThrow(() -> new NotFoundException("Request not found"));

        // Only the RECEIVER can answer. To anyone else, act like it doesn't exist.
        if (!contact.getReceiver().getId().equals(me.getId())) {
            throw new NotFoundException("Request not found");
        }
        if (contact.getStatus() != ContactStatus.PENDING) {
            throw new ConflictException("Request already answered");
        }

        contact.setStatus(accept ? ContactStatus.ACCEPTED : ContactStatus.REJECTED);
        // no save() needed: Hibernate "dirty checking" writes the change at the end of the transaction

        if (accept) {
            String requester = contact.getRequester().getUsername();
            presenceService.sendTo(requester, Map.of("type", "CONTACT_ACCEPTED", "username", me.getUsername()));
        }
        return toResponse(contact, me);
    }

    @Transactional(readOnly = true)
    public List<ContactResponse> getContacts(String myUsername) {
        User me = getUser(myUsername);
        return contactRepository.findAcceptedContacts(me)
                .stream()
                .map(c -> toResponse(c, me))
                .toList();
    }

    /** Usernames of all my accepted contacts - used to tell them when I go online/offline. */
    @Transactional(readOnly = true)
    public List<String> getContactUsernames(String myUsername) {
        return getContacts(myUsername).stream().map(ContactResponse::username).toList();
    }

    // ---------- helpers ----------

    private User getUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    private ContactResponse toResponse(Contact c, User me) {
        User other = c.getRequester().getId().equals(me.getId()) ? c.getReceiver() : c.getRequester();
        boolean online = c.getStatus() == ContactStatus.ACCEPTED && presenceService.isOnline(other.getUsername());
        return new ContactResponse(c.getId(), other.getUsername(), c.getStatus(), online, c.getCreatedAt());
    }
}
