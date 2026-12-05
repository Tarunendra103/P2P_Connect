package com.tarun.p2pconnect.repository;

import com.tarun.p2pconnect.entity.Contact;
import com.tarun.p2pconnect.entity.ContactStatus;
import com.tarun.p2pconnect.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ContactRepository extends JpaRepository<Contact, Long> {

    // Is there ANY row between these two users, in EITHER direction?
    @Query("""
           SELECT c FROM Contact c
           WHERE (c.requester = :a AND c.receiver = :b)
              OR (c.requester = :b AND c.receiver = :a)
           """)
    Optional<Contact> findBetween(@Param("a") User a, @Param("b") User b);

    // Requests waiting for ME to accept
    List<Contact> findByReceiverAndStatus(User receiver, ContactStatus status);

    // All my accepted contacts (I could be requester OR receiver)
    @Query("""
           SELECT c FROM Contact c
           WHERE (c.requester = :user OR c.receiver = :user)
             AND c.status = com.tarun.p2pconnect.entity.ContactStatus.ACCEPTED
           """)
    List<Contact> findAcceptedContacts(@Param("user") User user);
}
