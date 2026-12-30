package com.commercehub.auth.entity;

import java.util.UUID;

public record Account(UUID id, String email, String passwordHash, AccountRole role) {

    @Override
    public String toString() {
        return "Account[id=" + id + "]";
    }
}
