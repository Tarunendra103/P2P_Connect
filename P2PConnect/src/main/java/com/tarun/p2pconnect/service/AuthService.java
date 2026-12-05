package com.tarun.p2pconnect.service;

import com.tarun.p2pconnect.dto.AuthResponse;
import com.tarun.p2pconnect.dto.LoginRequest;
import com.tarun.p2pconnect.dto.RegisterRequest;
import com.tarun.p2pconnect.dto.UserResponse;
import com.tarun.p2pconnect.entity.User;
import com.tarun.p2pconnect.exception.ConflictException;
import com.tarun.p2pconnect.exception.UnauthorizedException;
import com.tarun.p2pconnect.repository.UserRepository;
import com.tarun.p2pconnect.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @Transactional
    public UserResponse register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.username())) {
            throw new ConflictException("Username already taken");
        }
        if (userRepository.existsByEmail(request.email())) {
            throw new ConflictException("Email already registered");
        }

        User user = User.builder()
                .username(request.username())
                .email(request.email())
                .password(passwordEncoder.encode(request.password()))   // HASH before saving
                .build();

        User saved = userRepository.save(user);

        return new UserResponse(saved.getId(), saved.getUsername(),
                saved.getEmail(), saved.getCreatedAt());
    }

    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByUsername(request.username())
                .orElseThrow(() -> new UnauthorizedException("Invalid username or password"));

        // same message for "no such user" and "wrong password" -> prevents user enumeration
        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new UnauthorizedException("Invalid username or password");
        }

        String token = jwtService.generateToken(user.getUsername());
        return new AuthResponse(token, "Bearer", jwtService.getExpirationMs(), user.getUsername());
    }
}
