package com.commercehub.user.service;

import com.commercehub.user.entity.User;
import com.commercehub.user.exception.ResourceNotFoundException;
import com.commercehub.user.repository.UserRepository;
import com.commercehub.user.security.ProfileIdentity;
import org.springframework.stereotype.Component;

@Component
public class ProfileLookup {
    private final UserRepository users;

    public ProfileLookup(UserRepository users) {
        this.users = users;
    }

    public User requireOwner(ProfileIdentity identity) {
        return users.findByIdentityIssuerAndIdentitySubjectAndDeletedFalse(identity.issuer(), identity.subject())
                .orElseThrow(() -> new ResourceNotFoundException("Profile not found"));
    }
}
