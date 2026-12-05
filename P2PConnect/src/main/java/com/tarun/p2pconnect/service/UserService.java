package com.tarun.p2pconnect.service;

import com.tarun.p2pconnect.dto.UserResponse;
import com.tarun.p2pconnect.entity.User;
import com.tarun.p2pconnect.exception.UnauthorizedException;
import com.tarun.p2pconnect.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;

    public UserResponse getByUsername(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UnauthorizedException("User no longer exists"));
        return new UserResponse(user.getId(), user.getUsername(), user.getEmail(), user.getCreatedAt());
    }
}
