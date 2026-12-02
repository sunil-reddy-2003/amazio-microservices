package com.amazio.user_service.service;

import com.amazio.user_service.dto.AuthenticationResult;
import com.amazio.user_service.dto.LoginResponseDto;
import com.amazio.user_service.entity.RefreshToken;
import com.amazio.user_service.entity.User;
import com.amazio.user_service.repository.RefreshTokenRepo;
import com.amazio.user_service.repository.UserRepo;
import com.amazio.user_service.security.jwt.JwtService;

import lombok.RequiredArgsConstructor;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TokenRefreshService {

    private final RefreshTokenRepo refreshTokenRepo;
    private final UserRepo userRepo;
    private final JwtService jwtService;

    @Transactional
    public AuthenticationResult refresh(String oldRefreshToken) {

        // 1. Validate the refresh JWT.
        if (!jwtService.validateRefreshToken(oldRefreshToken)) {
            throw new BadCredentialsException("Invalid refresh token");
        }

        // 2. Find the active token in the database.
        RefreshToken storedToken = refreshTokenRepo
                .findByTokenAndRevokedFalse(oldRefreshToken)
                .orElseThrow(() ->
                        new BadCredentialsException("Refresh token not found")
                );

        // 3. Check database expiry.
        if (storedToken.getExpiryDate().isBefore(Instant.now())) {
            storedToken.setRevoked(true);
            throw new BadCredentialsException("Refresh token expired");
        }

        // 4. Verify the user ID in the token matches the database record.
        UUID userId = jwtService.extractRefreshUserId(oldRefreshToken);

        if (!storedToken.getUserId().equals(userId)) {
            throw new BadCredentialsException("Invalid refresh token");
        }

        // 5. Find the user.
        User user = userRepo.findById(userId)
                .orElseThrow(() ->
                        new BadCredentialsException("User not found")
                );

        // 6. Revoke the old refresh token.
        storedToken.setRevoked(true);
        refreshTokenRepo.save(storedToken);

        // 7. Generate new tokens.
        String accessToken = jwtService.generateJwtToken(user);
        String newRefreshToken = jwtService.generateRefreshToken(user);

        // 8. Save the new refresh token.
        RefreshToken newStoredToken = RefreshToken.builder()
                .userId(userId)
                .token(newRefreshToken)
                .expiryDate(Instant.now().plusMillis(
                        jwtService.getRefreshExpirationTime()
                ))
                .revoked(false)
                .build();

        refreshTokenRepo.save(newStoredToken);

        // 9. Build the existing login response.
        LoginResponseDto response = new LoginResponseDto(
                accessToken,
                "Bearer",
                jwtService.getExpirationTime(),
                user.getUserId(),
                user.getEmail(),
                user.getFName(),
                user.getLName(),
                user.getMobile(),
                user.getUserRole().name()
        );

        return new AuthenticationResult(response, newRefreshToken);
    }

    @Transactional
    public void logout(String refreshToken) {

        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }

        refreshTokenRepo.findByTokenAndRevokedFalse(refreshToken)
                .ifPresent(token -> {
                    token.setRevoked(true);
                    refreshTokenRepo.save(token);
                });
    }
}