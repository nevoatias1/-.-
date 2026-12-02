package com.eventshare.security;

import com.eventshare.model.Role;
import com.eventshare.model.User;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.security.Principal;
import java.util.UUID;

public record CurrentUser(UUID id, String email, Role role) implements Principal {
    public static CurrentUser from(User user) {
        return new CurrentUser(user.getId(), user.getEmail(), user.getRole());
    }

    @Override
    @JsonIgnore
    public String getName() {
        return id.toString();
    }
}
