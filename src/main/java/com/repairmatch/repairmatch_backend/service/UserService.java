package com.repairmatch.repairmatch_backend.service;

import com.repairmatch.repairmatch_backend.dto.RegisterRequestDto;
import com.repairmatch.repairmatch_backend.dto.UserResponseDto;
import com.repairmatch.repairmatch_backend.model.User;
import com.repairmatch.repairmatch_backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.repairmatch.repairmatch_backend.exception.*;
import com.repairmatch.repairmatch_backend.dto.LoginRequestDto;
import com.repairmatch.repairmatch_backend.dto.LoginResponseDto;


import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokens;
    private final LoginAttemptLimiter loginAttempts;
    private final org.springframework.security.authentication.AuthenticationManager authenticationManager;
    private final ModelMapper modelMapper;


    @Transactional
    public UserResponseDto register(RegisterRequestDto request) {

        String email = request.getEmail()
                .strip()
                .toLowerCase(Locale.ROOT);

        if (userRepository.existsByEmail(email)) {
            throw new EmailAlreadyExistsException("El correo ya está registrado");
        }

        if (request.getPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new InvalidPasswordException();
        }

        String passwordHash = passwordEncoder.encode(request.getPassword());

        User user = new User(
                request.getName().strip(),
                email,
                passwordHash,
                request.getRole()
        );

        User savedUser = userRepository.saveAndFlush(user);

        return modelMapper.map(savedUser, UserResponseDto.class);
    }

    @Transactional
    public LoginResponseDto login(LoginRequestDto request) {
        String email = request.getEmail()
                .strip()
                .toLowerCase(Locale.ROOT);

        if (loginAttempts.isBlocked(request.getEmail())) {
            throw new com.repairmatch.repairmatch_backend.exception.TooManyLoginAttemptsException();
        }
        if (request.getPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
            loginAttempts.recordFailure(request.getEmail());
            throw new InvalidCredentialsException();
        }

        try {
            authenticationManager.authenticate(
                    org.springframework.security.authentication.UsernamePasswordAuthenticationToken.unauthenticated(email,request.getPassword()));
        } catch (org.springframework.security.core.AuthenticationException ex) {
            loginAttempts.recordFailure(request.getEmail());
            throw new InvalidCredentialsException();
        }
        loginAttempts.recordSuccess(request.getEmail());
        User user=userRepository.findByEmail(email).orElseThrow(InvalidCredentialsException::new);
        return refreshTokens.startSession(user);
    }
    @Transactional(readOnly = true)
    public UserResponseDto getCurrentUser(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountUnavailableException());

        return modelMapper.map(user, UserResponseDto.class);
    }
}