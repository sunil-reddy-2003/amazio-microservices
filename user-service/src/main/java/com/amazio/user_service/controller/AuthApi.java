package com.amazio.user_service.controller;

import com.amazio.user_service.dto.*;
import com.amazio.user_service.exception.AccessDeniedException;
import com.amazio.user_service.exception.UserAlreadyExistsException;
import com.amazio.user_service.exception.UserNotFoundException;
import com.amazio.user_service.service.AuthenticationService;
import com.amazio.user_service.service.PasswordResetService;
import com.amazio.user_service.service.TokenRefreshService;
import com.amazio.user_service.service.UserService;
import com.amazio.user_service.security.jwt.JwtService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@Slf4j
@RequiredArgsConstructor
public class AuthApi {

    private final UserService userService;
    private final AuthenticationService authenticationService;
    private final PasswordResetService passwordResetService;
    private final JwtService jwtService;
    private final TokenRefreshService tokenRefreshService;

    @Value("${app.cookie.secure:true}")
    private boolean cookieSecure;

    @Value("${app.cookie.same-site:None}")
    private String cookieSameSite;

    private ResponseCookie createRefreshCookie(String token) {

        return ResponseCookie.from("refreshToken", token)
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/api/v1/auth")
                .sameSite(cookieSameSite)
                .maxAge(Duration.ofMillis(
                        jwtService.getRefreshExpirationTime()
                ))
                .build();
    }

    @PostMapping("/signup")
    public ResponseEntity<Map<String, Object>> registerUser(
            @RequestBody RegisterUserDto registerUser
    ) {
        try {
            userService.registerUser(registerUser);

            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(Map.of(
                            "success", true,
                            "message", "Signed up successfully!!"
                    ));

        } catch (UserAlreadyExistsException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of(
                            "success", false,
                            "message", e.getMessage()
                    ));

        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of(
                            "success", false,
                            "message", e.getMessage()
                    ));
        }
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(
            @RequestBody LoginRequestDto request
    ) {
        try {
            AuthenticationResult result =
                    authenticationService.authenticateCustomer(request);

            ResponseCookie refreshCookie =
                    createRefreshCookie(result.refreshToken());

            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                    .body(Map.of(
                            "success", true,
                            "message", "Logged in successfully",
                            "data", result.response()
                    ));

        } catch (UserNotFoundException | BadCredentialsException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "success", false,
                            "message", e.getMessage()
                    ));

        } catch (AccessDeniedException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of(
                            "success", false,
                            "message", e.getMessage()
                    ));

        } catch (Exception e) {
            log.error("Login failed", e);

            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of(
                            "success", false,
                            "message", "Login failed"
                    ));
        }
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, Object>> forgotPassword(
            @RequestBody ForgotPasswordRequestDto request
    ) {
        passwordResetService.forgotPassword(request);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message",
                "If an account exists with this email, a password reset link will be sent."
        ));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Map<String, Object>> resetPassword(
            @RequestBody ResetPasswordRequestDto request
    ) {
        passwordResetService.resetPassword(request);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Password changed successfully"
        ));
    }

    @PostMapping("/adminlogin")
    public ResponseEntity<Map<String, Object>> adminLogin(
            @RequestBody LoginRequestDto request
    ) {
        try {
            AuthenticationResult result =
                    authenticationService.authenticateAdmin(request);

            ResponseCookie refreshCookie =
                    createRefreshCookie(result.refreshToken());

            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                    .body(Map.of(
                            "success", true,
                            "message", "Logged in successfully",
                            "data", result.response()
                    ));

        } catch (UserNotFoundException | BadCredentialsException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "success", false,
                            "message", e.getMessage()
                    ));

        } catch (AccessDeniedException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of(
                            "success", false,
                            "message", e.getMessage()
                    ));

        } catch (Exception e) {
            log.error("Admin login failed", e);

            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of(
                            "success", false,
                            "message", "Login failed"
                    ));
        }
    }

    @PostMapping("/refresh")
    public ResponseEntity<Map<String, Object>> refresh(
            @CookieValue(name = "refreshToken", required = false)
            String refreshToken
    ) {
        try {
            if (refreshToken == null || refreshToken.isBlank()) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of(
                                "success", false,
                                "message", "Refresh token missing"
                        ));
            }

            AuthenticationResult result =
                    tokenRefreshService.refresh(refreshToken);

            ResponseCookie cookie =
                    createRefreshCookie(result.refreshToken());

            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, cookie.toString())
                    .body(Map.of(
                            "success", true,
                            "message", "Token refreshed successfully",
                            "data", result.response()
                    ));

        } catch (Exception e) {
            log.error("Token refresh failed", e);

            ResponseCookie expiredCookie = createRefreshCookie("")
                    .mutate()
                    .maxAge(0)
                    .build();

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header(HttpHeaders.SET_COOKIE, expiredCookie.toString())
                    .body(Map.of(
                            "success", false,
                            "message", "Session expired. Please log in again."
                    ));
        }
    }
    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(
            @CookieValue(name = "refreshToken", required = false)
            String refreshToken
    ) {

        tokenRefreshService.logout(refreshToken);

        ResponseCookie expiredCookie = createRefreshCookie("")
                .mutate()
                .maxAge(0)
                .build();

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, expiredCookie.toString())
                .body(Map.of(
                        "success", true,
                        "message", "Logged out successfully"
                ));
    }
}