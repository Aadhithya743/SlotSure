package com.slotsure.dto;

import com.slotsure.model.Role;

public record AuthResponse(
        String token,
        String tokenType,
        String username,
        Role role
) {
}
