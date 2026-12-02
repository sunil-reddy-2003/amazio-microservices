package com.amazio.user_service.dto;


public record AuthenticationResult(
        LoginResponseDto response,
        String refreshToken
) {}