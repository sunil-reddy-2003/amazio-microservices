package com.amazio.user_service.service;

import com.amazio.user_service.dto.AuthenticationResult;
import com.amazio.user_service.entity.RefreshToken;
import com.amazio.user_service.entity.User;
import com.amazio.user_service.enums.UserEventType;
import com.amazio.user_service.enums.UserRole;
import com.amazio.user_service.exception.AccessDeniedException;
import com.amazio.user_service.exception.UserNotFoundException;
import com.amazio.user_service.kafka.UserEventProducer;
import com.amazio.user_service.repository.RefreshTokenRepo;
import com.amazio.user_service.repository.UserRepo;
import com.amazio.user_service.security.jwt.JwtService;
import com.amazio.user_service.dto.LoginRequestDto;
import com.amazio.user_service.dto.LoginResponseDto;

import lombok.RequiredArgsConstructor;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class AuthenticationService {

    private final UserRepo userRepo;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final UserEventProducer userEventProducer;
    private final RefreshTokenRepo refreshTokenRepo;

    @Transactional
    public AuthenticationResult authenticateCustomer(
            LoginRequestDto request
    ) {
        return authenticate(request, UserRole.CUSTOMER);
    }

    @Transactional
    public AuthenticationResult authenticateAdmin(
            LoginRequestDto request
    ) {
        return authenticate(request, UserRole.ADMIN);
    }

    @Transactional
    private AuthenticationResult authenticate(
            LoginRequestDto request,
            UserRole expectedRole
    ) {

        User user = userRepo.findByEmail(request.email())
                .orElse(null);

//         Return a generic failure for an unknown email.
        if (user == null) {
            throw new UserNotFoundException(
                    "User doesn't exist!"
            );
        }

        // Check the password before allowing login.
        if (!passwordEncoder.matches(
                request.password(),
                user.getPassword()
        )) {
            userEventProducer.publishUserEvent(
                    user.getUserId(),
                    user.getFName(),
                    user.getLName(),
                    user.getEmail(),
                    UserEventType.USER_LOGIN_FAILED.toString(),
                    "Login attempt failed"
            );
            throw new BadCredentialsException(
                    "Invalid password!"
            );
        }

        // Enforce the requested login role.
        if (user.getUserRole() != expectedRole) {
            throw new AccessDeniedException(
                    "This login is only for customers!"
            );
        }

        String token = jwtService.generateJwtToken(user);
        String refreshToken = jwtService.generateRefreshToken(user);

// Remove previous refresh tokens for this user.
        refreshTokenRepo.deleteByUserId(user.getUserId());

// Save the new refresh token.
        RefreshToken savedRefreshToken = RefreshToken.builder()
                .userId(user.getUserId())
                .token(refreshToken)
                .expiryDate(Instant.now().plusMillis(
                        jwtService.getRefreshExpirationTime()
                ))
                .revoked(false)
                .build();

        refreshTokenRepo.save(savedRefreshToken);

        userEventProducer.publishUserEvent(
                user.getUserId(),
                user.getFName(),
                user.getLName(),
                user.getEmail(),
                UserEventType.USER_LOGIN.toString(),
                "User logged in successfully"
        );

        LoginResponseDto response = new LoginResponseDto(
                token,
                "Bearer",
                jwtService.getExpirationTime(),
                user.getUserId(),
                user.getEmail(),
                user.getFName(),
                user.getLName(),
                user.getMobile(),
                user.getUserRole().name()
        );

        return new AuthenticationResult(response, refreshToken);
    }

}